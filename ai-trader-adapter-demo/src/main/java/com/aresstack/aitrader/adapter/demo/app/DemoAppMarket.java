package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The demo market as the whole application sees it. Prices and history are those of the
 * {@link DemoMarket} the trading desk reads, so chart, watchlist, order ticket and trade plan
 * show the same numbers. On top it lists the {@link DemoCompanies}, finds them by ISIN, fills
 * the day's figures of a quote (previous close, open, high, low) from the daily history, and
 * derives an order book and a list of single trades from the same price path.
 */
public final class DemoAppMarket implements InstrumentSearchPort, ListingPort, MarketDataPort, HistoricalDataPort, TickHistoryPort {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    /** The venue without an order book, to show how a window reports that. */
    private static final String NO_BOOK_VENUE = DemoMarket.QUIET_VENUE;

    private record DepthReader(Listing listing, int levels, Consumer<MarketDepthUpdate> onUpdate) {
    }

    private record TickReader(Listing listing, TickHistoryRequest request, Consumer<TickHistorySnapshot> onSnapshot) {
    }

    private final DemoMarket market;
    private final Clock clock;
    private final List<DepthReader> depthReaders = new CopyOnWriteArrayList<>();
    private final List<TickReader> tickReaders = new CopyOnWriteArrayList<>();

    public DemoAppMarket(DemoMarket market, Clock clock) {
        this.market = market;
        this.clock = clock;
        for (DemoCompanies.Company company : DemoCompanies.all()) {
            if (company.open() != null) market.list(company.instrument(), company.open(), company.halfSpread());
        }
        for (DemoEtfs.Fund fund : DemoEtfs.all()) market.list(fund.instrument(), fund.open(), "0.02");
        market.shape(DemoPullback.INSTRUMENT_ID, new DemoPullback());
    }

    // ── Instruments ─────────────────────────────────────────────

    @Override public List<Instrument> search(String query) {
        String term = query == null ? "" : query.strip();
        if (term.isEmpty()) return List.of();
        Map<String, Instrument> found = new LinkedHashMap<>();
        String upper = term.toUpperCase(Locale.ROOT);
        for (DemoCompanies.Company company : DemoCompanies.all()) {
            if (company.isin().contains(upper)) found.put(company.instrument().id(), company.instrument());
        }
        for (DemoEtfs.Fund fund : DemoEtfs.all()) {
            if (fund.instrument().isin().contains(upper)) found.put(fund.instrument().id(), fund.instrument());
        }
        for (Instrument instrument : market.search(term)) found.putIfAbsent(instrument.id(), DemoCompanies.withIsin(instrument));
        return List.copyOf(found.values());
    }

    @Override public Optional<Instrument> resolve(String instrumentId) {
        return market.resolve(instrumentId).map(DemoCompanies::withIsin);
    }

    @Override public List<Listing> findListings(Instrument instrument) {
        // A caller may know the instrument only by its id, e.g. from a stored watchlist.
        Instrument known = instrument.exchangeIds().isEmpty() ? market.resolve(instrument.id()).orElse(instrument) : instrument;
        return market.findListings(known);
    }

    // ── Quotes ──────────────────────────────────────────────────

    @Override public MarketDataSnapshot load(Listing listing) {
        return withDayFigures(market.load(listing));
    }

    @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
        return market.subscribe(listing, snapshot -> onSnapshot.accept(withDayFigures(snapshot)), onError);
    }

    private MarketDataSnapshot withDayFigures(MarketDataSnapshot snapshot) {
        if (snapshot.previousClose().isPresent() && snapshot.open().isPresent()) return snapshot;
        List<Candle> days;
        try {
            LocalDate today = clock.instant().atZone(ZONE).toLocalDate();
            days = market.load(snapshot.listing(), new HistoryRequest(today.minusDays(10), AggregationPeriod.ONE_DAY)).candles();
        } catch (RuntimeException unavailable) {
            return snapshot;
        }
        if (days.isEmpty()) return snapshot;
        Candle day = days.getLast();
        Optional<BigDecimal> previous = days.size() > 1 ? Optional.of(days.get(days.size() - 2).close()) : Optional.empty();
        return new MarketDataSnapshot(snapshot.listing(), snapshot.quality(), snapshot.last(), snapshot.bid(), snapshot.ask(),
                snapshot.previousClose().or(() -> previous), snapshot.open().or(() -> Optional.of(day.open())),
                snapshot.high().or(() -> Optional.of(day.high())), snapshot.low().or(() -> Optional.of(day.low())),
                snapshot.dayVolume().or(() -> Optional.ofNullable(day.volume())), snapshot.receivedAt());
    }

    // ── History ─────────────────────────────────────────────────

    @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
        return market.load(listing, inDemoTime(request));
    }

    /**
     * Windows ask for "the last N days" counted from the real date. With a frozen demo clock that
     * start can lie after the demo's today, and the answer would be empty; the start is therefore
     * moved back by the distance between the real date and the demo date. A running clock changes nothing.
     */
    private HistoryRequest inDemoTime(HistoryRequest request) {
        long ahead = java.time.temporal.ChronoUnit.DAYS.between(clock.instant().atZone(ZONE).toLocalDate(), LocalDate.now(ZONE));
        return ahead <= 0 ? request : new HistoryRequest(request.startDate().minusDays(ahead), request.period());
    }

    @Override public Subscription subscribe(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> onSnapshot,
                                            Consumer<Throwable> onError) {
        return market.subscribe(listing, inDemoTime(request), onSnapshot, onError);
    }

    // ── Order book ──────────────────────────────────────────────

    @Override public Subscription subscribeDepth(Listing listing, int levels, Consumer<MarketDepthUpdate> onUpdate,
                                                 Consumer<Throwable> onError) {
        DepthReader reader = new DepthReader(listing, Math.max(1, levels), onUpdate);
        onUpdate.accept(depth(reader));
        depthReaders.add(reader);
        return () -> depthReaders.remove(reader);
    }

    private MarketDepthUpdate depth(DepthReader reader) {
        Instant now = clock.instant();
        MarketDataSnapshot quote = market.load(reader.listing());
        if (reader.listing().exchangeId().equals(NO_BOOK_VENUE) || quote.bid().isEmpty() || quote.ask().isEmpty()) {
            return new MarketDepthUpdate.NotProvided(quote.quality(), now);
        }
        BigDecimal bid = quote.bid().get().price();
        BigDecimal ask = quote.ask().get().price();
        BigDecimal step = ask.subtract(bid).max(BigDecimal.ONE.movePointLeft(Math.max(2, bid.scale())));
        int seed = Math.floorMod(reader.listing().id().value().hashCode(), 7);
        List<BookEntry> bids = new ArrayList<>();
        List<BookEntry> asks = new ArrayList<>();
        for (int level = 0; level < reader.levels(); level++) {
            BigDecimal offset = step.multiply(BigDecimal.valueOf(level));
            if (bid.subtract(offset).signum() > 0) {
                bids.add(BookEntry.priced(BookSide.BID, bid.subtract(offset), size(seed, level)).at(now));
            }
            asks.add(BookEntry.priced(BookSide.ASK, ask.add(offset), size(seed + 3, level)).at(now));
        }
        return new MarketDepthUpdate.Snapshot(bids, asks, quote.quality(), now);
    }

    private static BigDecimal size(int seed, int level) {
        return BigDecimal.valueOf(100L * (1 + Math.floorMod(seed * 5 + level * 3, 9)) * (level + 1));
    }

    // ── Single trades ───────────────────────────────────────────

    @Override public Subscription subscribe(Listing listing, TickHistoryRequest request, Consumer<TickHistorySnapshot> onSnapshot,
                                            Consumer<Throwable> onError) {
        TickReader reader = new TickReader(listing, request, onSnapshot);
        onSnapshot.accept(ticks(reader));
        tickReaders.add(reader);
        return () -> tickReaders.remove(reader);
    }

    /** One trade per minute of the session, oldest first, as far back as the minute history reaches. */
    private TickHistorySnapshot ticks(TickReader reader) {
        Instant now = clock.instant();
        LocalDate from = reader.request().start().atZone(ZONE).toLocalDate();
        List<Candle> minutes = market.load(reader.listing(), new HistoryRequest(from, AggregationPeriod.ONE_MINUTE)).candles();
        List<TradeTick> ticks = new ArrayList<>();
        for (Candle minute : minutes) {
            if (minute.time().isBefore(reader.request().start()) || minute.time().isAfter(now)) continue;
            long size = 10L * (1 + Math.floorMod(minute.time().getEpochSecond() / 60 * 7 + reader.listing().id().value().hashCode(), 40));
            ticks.add(new TradeTick(minute.time(), minute.close(), BigDecimal.valueOf(size)));
        }
        int limit = reader.request().limit();
        if (ticks.size() > limit) ticks = ticks.subList(ticks.size() - limit, ticks.size());
        return new TickHistorySnapshot(reader.listing(), reader.request(), ticks, 0, now);
    }

    // ── Clockwork ───────────────────────────────────────────────

    /** Deliver quotes, histories, order books and trades again, as of the clock's current time. */
    public void tick() {
        market.tick();
        for (DepthReader reader : depthReaders) {
            try {
                reader.onUpdate().accept(depth(reader));
            } catch (RuntimeException down) {
                // An outage is reported through the quote and history streams; the book just stops moving.
            }
        }
        for (TickReader reader : tickReaders) {
            try {
                reader.onSnapshot().accept(ticks(reader));
            } catch (RuntimeException down) {
                // See above.
            }
        }
    }

    /** Forget the readers of order books and trades, as a lost connection does. */
    void dropStreams() {
        depthReaders.clear();
        tickReaders.clear();
    }

    public int openStreams() {
        return market.openStreams() + depthReaders.size() + tickReaders.size();
    }
}
