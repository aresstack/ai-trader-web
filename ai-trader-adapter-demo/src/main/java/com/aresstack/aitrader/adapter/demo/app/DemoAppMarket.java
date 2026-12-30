package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.domain.AggregationPeriod;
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
 * show the same numbers. On top it lists the {@link DemoCompanies} and the American ones of
 * {@link DemoUsCompanies}, finds them by ISIN, computes the indexes from their members, fills
 * the day's figures of a quote (previous close, open, high, low) from the daily history, and
 * derives an order book and a list of single trades from the same price path.
 */
public final class DemoAppMarket implements InstrumentSearchPort, ListingPort, MarketDataPort, HistoricalDataPort, TickHistoryPort {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private record DepthReader(Listing listing, int levels, Consumer<MarketDepthUpdate> onUpdate) {
    }

    private record TickReader(Listing listing, TickHistoryRequest request, Consumer<TickHistorySnapshot> onSnapshot) {
    }

    private final DemoMarket market;
    private final Clock clock;
    private final List<DepthReader> depthReaders = new CopyOnWriteArrayList<>();
    private final List<TickReader> tickReaders = new CopyOnWriteArrayList<>();
    private final List<IndexQuoteReader> indexQuoteReaders = new CopyOnWriteArrayList<>();
    private final List<IndexHistoryReader> indexHistoryReaders = new CopyOnWriteArrayList<>();

    private record IndexQuoteReader(Listing listing, Consumer<MarketDataSnapshot> onSnapshot) {
    }

    private record IndexHistoryReader(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> onSnapshot) {
    }

    public DemoAppMarket(DemoMarket market, Clock clock) {
        this.market = market;
        this.clock = clock;
        for (DemoCompanies.Company company : DemoCompanies.all()) {
            if (company.open() != null) {
                market.list(company.instrument(), company.open(), company.halfSpread());
                // The listed companies swing inside the day, so the index over them has a course worth reading.
                market.lively(company.instrument().id());
            }
        }
        for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
            market.list(share.company().instrument(), share.company().open(), share.company().halfSpread());
            market.course(share.company().instrument().id(), DemoUsPrices.course(share));
        }
        for (DemoEtfs.Fund fund : DemoEtfs.all()) market.list(fund.instrument(), fund.open(), "0.02");
        DemoTodayMarkets.listAt(market);
        // Quarterly figures move the companies of Demo Xetra as they move the American ones.
        for (DemoCompanies.Company company : DemoCompanies.all()) market.shape(company.instrument().id(), DemoReports.course(company.instrument().id()));
        market.shape(DemoPullback.INSTRUMENT_ID, new DemoPullback());
    }

    // ── Instruments ─────────────────────────────────────────────

    @Override public List<Instrument> search(String query) {
        String term = query == null ? "" : query.strip();
        if (term.isEmpty()) return List.of();
        Map<String, Instrument> found = new LinkedHashMap<>();
        String upper = term.toUpperCase(Locale.ROOT);
        for (DemoCompanies.Company company : DemoCompanies.everywhere()) {
            if (company.isin().contains(upper)) found.put(company.instrument().id(), company.instrument());
        }
        for (DemoEtfs.Fund fund : DemoEtfs.all()) {
            if (fund.instrument().isin().contains(upper)) found.put(fund.instrument().id(), fund.instrument());
        }
        for (Instrument instrument : market.search(term)) found.putIfAbsent(instrument.id(), DemoCompanies.withIsin(instrument));
        for (DemoIndexes.Basket basket : DemoIndexes.priced()) {
            Instrument index = basket.instrument();
            if ((index.name() + " " + index.id() + " " + index.isin() + " " + index.symbol()).toUpperCase(Locale.ROOT).contains(upper)) {
                found.put(index.id(), index);
            }
        }
        return List.copyOf(found.values());
    }

    @Override public Optional<Instrument> resolve(String instrumentId) {
        Optional<Instrument> index = DemoIndexes.basketOfInstrument(instrumentId).map(DemoIndexes.Basket::instrument);
        return index.isPresent() ? index : market.resolve(instrumentId).map(DemoCompanies::withIsin);
    }

    // ── The indexes over the companies ──────────────────────────

    private static boolean isIndex(Listing listing) {
        return DemoIndexes.basketOfInstrument(listing.instrumentId()).isPresent();
    }

    private static DemoIndexes.Basket basket(Listing listing) {
        return DemoIndexes.basketOfInstrument(listing.instrumentId()).orElseThrow();
    }

    private static Listing home(DemoCompanies.Company company) {
        return DemoMarket.listing(company.instrument(), company.instrument().exchangeIds().getFirst());
    }

    /** The index level is the sum of its members' prices times their index factors, at every instant. */
    private MarketDataSnapshot indexQuote(Listing listing) {
        DemoIndexes.Basket basket = basket(listing);
        Instant now = clock.instant();
        Instant time = Instant.EPOCH;
        BigDecimal level = BigDecimal.ZERO;
        for (DemoCompanies.Company company : basket.companies()) {
            MarketDataSnapshot.Quote last = market.load(home(company)).last().orElseThrow();
            level = level.add(last.price().multiply(basket.pointsPerPrice(company)));
            if (last.time() != null && last.time().isAfter(time)) time = last.time();
        }
        level = level.setScale(2, java.math.RoundingMode.HALF_EVEN);
        return withDayFigures(new MarketDataSnapshot(listing, "realtime",
                Optional.of(new MarketDataSnapshot.Quote(level, BigDecimal.ZERO, time)), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), now));
    }

    /** Daily candles of an index from the days that are over; ten years of sixty members are not summed up twice. */
    private record IndexDays(LocalDate from, LocalDate until, List<Candle> candles) {
    }

    private final Map<String, IndexDays> indexDays = new java.util.concurrent.ConcurrentHashMap<>();

    private HistoricalDataSnapshot indexHistory(Listing listing, HistoryRequest request) {
        List<Candle> candles = request.period() == AggregationPeriod.ONE_DAY ? indexDays(listing, request.startDate())
                : sums(basket(listing), request);
        return new HistoricalDataSnapshot(listing, request.period(), candles, null, null);
    }

    private List<Candle> indexDays(Listing listing, LocalDate from) {
        DemoIndexes.Basket basket = basket(listing);
        LocalDate today = clock.instant().atZone(ZONE).toLocalDate();
        // The last week is summed up anew each time: its newest day still moves.
        LocalDate settled = today.minusDays(7);
        IndexDays known = indexDays.get(listing.instrumentId());
        if (known == null || known.from().isAfter(from) || known.until().isBefore(settled.minusDays(7)) || known.until().isAfter(settled)) {
            List<Candle> days = sums(basket, new HistoryRequest(from, AggregationPeriod.ONE_DAY)).stream()
                    .filter(candle -> !candle.time().atZone(ZONE).toLocalDate().isAfter(settled)).toList();
            known = new IndexDays(from, settled, days);
            indexDays.put(listing.instrumentId(), known);
        }
        List<Candle> candles = new ArrayList<>(known.candles().stream()
                .filter(candle -> !candle.time().atZone(ZONE).toLocalDate().isBefore(from)).toList());
        LocalDate open = known.until().plusDays(1);
        candles.addAll(sums(basket, new HistoryRequest(open.isBefore(from) ? from : open, AggregationPeriod.ONE_DAY)));
        return candles;
    }

    private List<Candle> sums(DemoIndexes.Basket basket, HistoryRequest request) {
        Map<Instant, BigDecimal[]> sums = new java.util.TreeMap<>();
        Map<Instant, Integer> counts = new java.util.HashMap<>();
        for (DemoCompanies.Company company : basket.companies()) {
            BigDecimal factor = basket.pointsPerPrice(company);
            for (Candle candle : market.load(home(company), request).candles()) {
                BigDecimal[] sum = sums.computeIfAbsent(candle.time(), time -> new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
                sum[0] = sum[0].add(candle.open().multiply(factor));
                sum[1] = sum[1].add(candle.close().multiply(factor));
                counts.merge(candle.time(), 1, Integer::sum);
            }
        }
        List<Candle> candles = new ArrayList<>();
        for (Map.Entry<Instant, BigDecimal[]> entry : sums.entrySet()) {
            if (counts.get(entry.getKey()) != basket.companies().size()) continue;
            BigDecimal open = entry.getValue()[0].setScale(2, java.math.RoundingMode.HALF_EVEN);
            BigDecimal close = entry.getValue()[1].setScale(2, java.math.RoundingMode.HALF_EVEN);
            candles.add(new Candle(entry.getKey(), open, open.max(close), open.min(close), close, 0L));
        }
        return candles;
    }

    @Override public List<Listing> findListings(Instrument instrument) {
        Optional<Instrument> index = DemoIndexes.basketOfInstrument(instrument.id()).map(DemoIndexes.Basket::instrument);
        if (index.isPresent()) return List.of(DemoMarket.listing(index.get(), index.get().exchangeIds().getFirst()));
        // A caller may know the instrument only by its id, e.g. from a stored watchlist.
        Instrument known = instrument.exchangeIds().isEmpty() ? market.resolve(instrument.id()).orElse(instrument) : instrument;
        return market.findListings(known);
    }

    // ── Quotes ──────────────────────────────────────────────────

    @Override public MarketDataSnapshot load(Listing listing) {
        if (isIndex(listing)) return indexQuote(listing);
        return withDayFigures(market.load(listing));
    }

    @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
        if (isIndex(listing)) {
            IndexQuoteReader reader = new IndexQuoteReader(listing, onSnapshot);
            onSnapshot.accept(indexQuote(listing));
            indexQuoteReaders.add(reader);
            return () -> indexQuoteReaders.remove(reader);
        }
        return market.subscribe(listing, snapshot -> onSnapshot.accept(withDayFigures(snapshot)), onError);
    }

    /** Whether other investors' orders wait there: not at an issuer, a bank, or an index. */
    private boolean book(Listing listing) {
        return DemoBook.at(listing) && !isIndex(listing) && !market.quotedByIssuer(listing.instrumentId());
    }

    /** The pieces at bid and ask are those of the order book, so that every window says the same. */
    private MarketDataSnapshot withPieces(MarketDataSnapshot snapshot) {
        return !book(snapshot.listing()) || market.scripted(snapshot.listing()) ? snapshot
                : new MarketDataSnapshot(snapshot.listing(), snapshot.quality(), snapshot.last(), pieces(snapshot, BookSide.BID), pieces(snapshot, BookSide.ASK),
                snapshot.previousClose(), snapshot.open(), snapshot.high(), snapshot.low(), snapshot.dayVolume(), snapshot.receivedAt());
    }

    private static Optional<MarketDataSnapshot.Quote> pieces(MarketDataSnapshot snapshot, BookSide side) {
        return (side == BookSide.BID ? snapshot.bid() : snapshot.ask()).map(quote -> DemoBook.side(snapshot, side, 1).stream().findFirst()
                .map(best -> new MarketDataSnapshot.Quote(quote.price(), best.size(), quote.time())).orElse(quote));
    }

    private MarketDataSnapshot withDayFigures(MarketDataSnapshot quoted) {
        MarketDataSnapshot snapshot = withPieces(quoted);
        if (snapshot.previousClose().isPresent() && snapshot.open().isPresent()) return snapshot;
        List<Candle> days;
        try {
            LocalDate today = clock.instant().atZone(ZONE).toLocalDate();
            HistoryRequest lastDays = new HistoryRequest(today.minusDays(10), AggregationPeriod.ONE_DAY);
            days = isIndex(snapshot.listing()) ? indexHistory(snapshot.listing(), lastDays).candles()
                    : market.load(snapshot.listing(), lastDays).candles();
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
        if (isIndex(listing)) return indexHistory(listing, inDemoTime(request));
        return market.load(listing, inDemoTime(request));
    }

    /**
     * Windows ask for "the last N days" counted from the real date. With a frozen demo clock that
     * start can lie after the demo's today, and the answer would be empty; the start is therefore
     * moved back by the distance between the real date and the demo date. A running clock changes nothing.
     */
    private HistoryRequest inDemoTime(HistoryRequest request) {
        long ahead = java.time.temporal.ChronoUnit.DAYS.between(clock.instant().atZone(ZONE).toLocalDate(), LocalDate.now(ZONE));
        return ahead <= 0 ? request : new HistoryRequest(request.startDate().minusDays(ahead), request.period(),
                request.start() == null ? null : request.start().minus(ahead, java.time.temporal.ChronoUnit.DAYS));
    }

    @Override public Subscription subscribe(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> onSnapshot,
                                            Consumer<Throwable> onError) {
        if (isIndex(listing)) {
            IndexHistoryReader reader = new IndexHistoryReader(listing, inDemoTime(request), onSnapshot);
            onSnapshot.accept(indexHistory(listing, reader.request()));
            indexHistoryReaders.add(reader);
            return () -> indexHistoryReaders.remove(reader);
        }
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
        Listing listing = reader.listing();
        MarketDataSnapshot quote = load(listing);
        if (!book(listing) || quote.bid().isEmpty() || quote.ask().isEmpty()) {
            return new MarketDepthUpdate.NotProvided(quote.quality(), clock.instant());
        }
        return new MarketDepthUpdate.Snapshot(DemoBook.side(quote, BookSide.BID, reader.levels()), DemoBook.side(quote, BookSide.ASK, reader.levels()), quote.quality(),
                quote.last().map(MarketDataSnapshot.Quote::time).orElseGet(clock::instant));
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
        for (IndexQuoteReader reader : indexQuoteReaders) {
            try {
                reader.onSnapshot().accept(indexQuote(reader.listing()));
            } catch (RuntimeException down) {
                // An outage is reported through the members' streams.
            }
        }
        for (IndexHistoryReader reader : indexHistoryReaders) {
            try {
                reader.onSnapshot().accept(indexHistory(reader.listing(), reader.request()));
            } catch (RuntimeException down) {
                // See above.
            }
        }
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
        indexQuoteReaders.clear();
        indexHistoryReaders.clear();
    }

    public int openStreams() {
        return market.openStreams() + depthReaders.size() + tickReaders.size() + indexQuoteReaders.size() + indexHistoryReaders.size();
    }
}
