package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** An invented broker: securities, prices, candles and headlines, everything set by the test. All work runs at once. */
final class TodayMarket implements InstrumentSearchPort, ListingPort, HistoricalDataPort, MarketDataPort, NewsPort {
    static final Executor AT_ONCE = Runnable::run;

    final Map<String, Instrument> instruments = new LinkedHashMap<>();
    final Map<String, Listing> listings = new LinkedHashMap<>();
    final Map<ListingId, MarketDataSnapshot> prices = new HashMap<>();
    final Map<ListingId, List<Candle>> quarters = new HashMap<>();
    final Map<ListingId, List<Candle>> days = new HashMap<>();
    final List<NewsHeadline> news = new ArrayList<>();
    final Map<ListingId, Consumer<MarketDataSnapshot>> streams = new LinkedHashMap<>();
    final AtomicLong nanos = new AtomicLong(1);
    final MarketOverview overview = new MarketOverview(this, this, this, this, this);
    boolean streaming = true;
    Instant now;

    TodayMarket(String berlin) {
        now = berlin(berlin);
    }

    static Instant berlin(String time) {
        return LocalDateTime.parse(time).atZone(TodayMoment.ZONE).toInstant();
    }

    TodayMoment moment() {
        return TodayMoment.at(now);
    }

    /** A security with one venue; its id is "I-" and the ISIN. */
    Listing add(String isin, String name, String currency) {
        Instrument instrument = new Instrument("I-" + isin, name, "", currency, isin, "", BigDecimal.ONE, List.of("ETR"));
        Listing listing = new Listing(new ListingId("L-" + isin), instrument.id(), "ETR", "Xetra", currency, BigDecimal.ONE);
        instruments.put(isin, instrument);
        listings.put(isin, listing);
        return listing;
    }

    Instrument instrument(String isin) {
        return instruments.get(isin);
    }

    void price(String isin, double last, double close, String berlin) {
        Listing listing = listings.get(isin);
        MarketDataSnapshot snapshot = snapshot(listing, last, close, berlin(berlin));
        prices.put(listing.id(), snapshot);
        Consumer<MarketDataSnapshot> stream = streams.get(listing.id());
        if (stream != null) stream.accept(snapshot);
    }

    static MarketDataSnapshot snapshot(Listing listing, double last, double close, Instant at) {
        return new MarketDataSnapshot(listing, "realtime", Optional.of(new MarketDataSnapshot.Quote(BigDecimal.valueOf(last), BigDecimal.TEN, at)), Optional.empty(),
                Optional.empty(), Optional.of(BigDecimal.valueOf(close)), Optional.empty(), Optional.of(BigDecimal.valueOf(Math.max(last, close))),
                Optional.of(BigDecimal.valueOf(Math.min(last, close))), Optional.empty(), at);
    }

    static Candle candle(Instant at, double open, double close) {
        return new Candle(at, BigDecimal.valueOf(open), BigDecimal.valueOf(Math.max(open, close)), BigDecimal.valueOf(Math.min(open, close)), BigDecimal.valueOf(close), 100L);
    }

    /** Daily closes of consecutive weekdays, the last one on the given day. */
    void closes(String isin, LocalDate last, double... closes) {
        List<Candle> candles = new ArrayList<>();
        LocalDate day = last;
        for (int i = closes.length - 1; i >= 0; i--) {
            candles.add(0, candle(day.atStartOfDay(TodayMoment.ZONE).toInstant(), closes[i], closes[i]));
            day = day.minusDays(day.getDayOfWeek().getValue() == 1 ? 3 : 1);
        }
        days.put(listings.get(isin).id(), candles);
    }

    static AccountPosition position(String isin, double quantity, double cost) {
        return new AccountPosition("I-" + isin, BigDecimal.valueOf(quantity), BigDecimal.valueOf(cost), null);
    }

    Watchlist watchlist(String name, String... isins) {
        List<WatchlistEntry> entries = new ArrayList<>();
        for (String isin : isins) entries.add(new WatchlistEntry(instruments.get(isin).name(), listings.get(isin), "", isin, ""));
        return new Watchlist(name, name, entries);
    }

    TodayInstruments instruments() {
        return new TodayInstruments(overview, null, AT_ONCE, nanos::get);
    }

    TodayQuotes quotes() {
        TodayQuotes quotes = new TodayQuotes(overview, AT_ONCE, nanos::get);
        quotes.online(true);
        return quotes;
    }

    DayCourses courses() {
        return new DayCourses(overview, AT_ONCE, nanos::get, () -> now);
    }

    @Override public List<Instrument> search(String query) {
        return instruments.values().stream().filter(instrument -> query.equalsIgnoreCase(instrument.isin()) || query.equalsIgnoreCase(instrument.id())).toList();
    }

    @Override public Optional<Instrument> resolve(String instrumentId) {
        return instruments.values().stream().filter(instrument -> instrument.id().equals(instrumentId)).findFirst();
    }

    @Override public List<Listing> findListings(Instrument instrument) {
        return listings.values().stream().filter(listing -> listing.instrumentId().equals(instrument.id())).toList();
    }

    @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
        List<Candle> candles = (request.period() == AggregationPeriod.ONE_DAY ? days : quarters).get(listing.id());
        if (candles == null) throw new IllegalStateException("Keine Kurse");
        return new HistoricalDataSnapshot(listing, request.period(), candles, null, null);
    }

    @Override public MarketDataSnapshot load(Listing listing) {
        MarketDataSnapshot snapshot = prices.get(listing.id());
        if (snapshot == null) throw new IllegalStateException("Kein Kurs");
        return snapshot;
    }

    @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
        if (!streaming) throw new UnsupportedOperationException("Keine laufenden Kurse");
        streams.put(listing.id(), onSnapshot);
        MarketDataSnapshot known = prices.get(listing.id());
        if (known != null) onSnapshot.accept(known);
        return () -> streams.remove(listing.id());
    }

    @Override public List<NewsHeadline> loadNews() {
        return List.copyOf(news);
    }
}
