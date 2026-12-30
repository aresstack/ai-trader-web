package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.trading.data.BarSeries;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The synthetic market of the demo data supply: a handful of instruments around the shared
 * fixtures, their listings, quotes and candle history. Everything is a pure function of the
 * clock and the instrument, so a fixed clock gives the same numbers in every run; tests can
 * script single quotes, histories, stream failures and outages on top. Nothing here is a real
 * security or a real price.
 *
 * <p>Venues of the demo underlying differ on purpose: one in real time, one delayed, one whose
 * quote is half an hour old, so quote quality and source selection can be exercised offline.
 */
public final class DemoMarket implements InstrumentSearchPort, ListingPort, MarketDataPort, HistoricalDataPort {
    public static final String DELAYED_VENUE = "DEMO-FRA";
    public static final String QUIET_VENUE = "DEMO-TGT";
    public static final String FX_VENUE = "DEMO-FX";
    public static final Instrument UNDERLYING = new Instrument("DEMO-A", "Demo Industrie AG", "Demo Xetra", "EUR", "", "DEMOA1",
            BigDecimal.ONE, List.of("XETRA", DELAYED_VENUE, QUIET_VENUE), "DMA", "Aktie");
    public static final Instrument US_UNDERLYING = new Instrument("DEMO-US", "Demo US Corp", "Demo Xetra", "USD", "", "DEMOU1",
            BigDecimal.ONE, List.of("XETRA"), "DMU", "Aktie");
    /** Two shares with almost the same name, for an underlying that cannot be resolved uniquely. */
    public static final Instrument TWIN_A = new Instrument("DEMO-T1", "Demo Zwilling AG St.", "Demo Xetra", "EUR", "", "DEMOT1",
            BigDecimal.ONE, List.of("XETRA"), "DT1", "Aktie");
    public static final Instrument TWIN_B = new Instrument("DEMO-T2", "Demo Zwilling AG Vz.", "Demo Xetra", "EUR", "", "DEMOT2",
            BigDecimal.ONE, List.of("XETRA"), "DT2", "Aktie");
    public static final Instrument PRODUCT = product("DEMO-DC1", "Demo Discount-Call 1", "DEMO01");
    public static final Instrument SECOND_PRODUCT = product("DEMO-DC2", "Demo Discount-Call 2", "DEMO02");
    public static final Instrument USD_PRODUCT = product("DEMO-DCUSD", "Demo Discount-Call USD", "DEMO03");
    public static final Instrument TURBO = product("DEMO-TL1", "Demo Turbo Long", "DEMO04");
    public static final Instrument TWIN_PRODUCT = product("DEMO-DC5", "Demo Discount-Call Zwilling", "DEMO05");
    public static final Instrument EURUSD = new Instrument("DEMO-EURUSD", "EUR/USD", "Demo Devisen", "USD", "", "", BigDecimal.ONE,
            List.of(FX_VENUE), "EURUSD", "Spot");
    public static final Listing EURUSD_LISTING = new Listing(new ListingId("DEMO-EURUSD." + FX_VENUE), "DEMO-EURUSD", FX_VENUE,
            "Demo Devisen", "USD", BigDecimal.ONE);

    private static final ZoneId ZONE = TradingFixtures.ZONE;
    private static final LocalDate ANCHOR = LocalDate.of(2025, 1, 1);
    private static final List<Instrument> INSTRUMENTS = List.of(UNDERLYING, US_UNDERLYING, TWIN_A, TWIN_B, PRODUCT, SECOND_PRODUCT,
            USD_PRODUCT, TURBO, TWIN_PRODUCT, EURUSD);
    /** Opening price of the walk and half the spread, per instrument. */
    private static final Map<String, String[]> BASE = Map.of(
            "DEMO-A", new String[] {"100.00", "0.02"}, "DEMO-US", new String[] {"150.00", "0.05"},
            "DEMO-T1", new String[] {"40.00", "0.02"}, "DEMO-T2", new String[] {"38.00", "0.02"},
            "DEMO-DC1", new String[] {"2.11", "0.01"}, "DEMO-DC2", new String[] {"1.56", "0.01"},
            "DEMO-DCUSD", new String[] {"1.20", "0.01"}, "DEMO-TL1", new String[] {"1.05", "0.01"},
            "DEMO-DC5", new String[] {"0.80", "0.01"}, "DEMO-EURUSD", new String[] {TradingFixtures.USD_PER_EUR, "0.0001"});

    private record QuoteReader(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
    }

    private record HistoryReader(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> onSnapshot,
                                 Consumer<Throwable> onError) {
    }

    private record HistoryKey(String listingId, AggregationPeriod period) {
    }

    private final Clock clock;
    private final Map<String, MarketDataSnapshot> scriptedQuotes = new ConcurrentHashMap<>();
    private final Map<HistoryKey, List<Candle>> scriptedHistory = new ConcurrentHashMap<>();
    private final List<QuoteReader> quoteReaders = new CopyOnWriteArrayList<>();
    private final List<HistoryReader> historyReaders = new CopyOnWriteArrayList<>();
    /** Instruments listed on top of the fixed ones, e.g. the companies of the application-wide demo. */
    private final List<Instrument> listed = new CopyOnWriteArrayList<>();
    private final Map<String, String[]> listedBase = new ConcurrentHashMap<>();
    private final Map<String, DayShape> shapes = new ConcurrentHashMap<>();
    private final java.util.Set<String> lively = ConcurrentHashMap.newKeySet();
    private final Map<String, Course> courses = new ConcurrentHashMap<>();
    private volatile boolean down;

    /**
     * A course laid over an instrument's seeded walk, e.g. a long rise with a setback at the end,
     * so that a screener or a strategy finds its pattern in the demo data. It applies to quotes and
     * to every history alike.
     */
    public interface DayShape {
        /** Factor on all prices of {@code day}, seen from {@code today}. */
        double factor(LocalDate day, LocalDate today);

        /** Traded pieces of a whole day. */
        default long volume(LocalDate day, LocalDate today) {
            return 100_000L;
        }
    }

    /**
     * Daily prices that are not the seeded walk of this market, e.g. ten years of an invented American share, with the
     * hours its exchange trades. Before the first bell of a day the last session's close is the price, as on a real
     * exchange. A {@link DayShape} may lie on top; its "today" is then the last session that has begun.
     */
    public interface Course {
        record Day(LocalDate day, double open, double high, double low, double close, long volume) {
        }

        /** The trading days from {@code from} to {@code to}, both included, oldest first; the same day never changes. */
        List<Day> days(LocalDate from, LocalDate to);

        ZoneId zone();

        LocalTime open();

        LocalTime close();
    }

    public DemoMarket(Clock clock) {
        this.clock = clock;
    }

    private static Instrument product(String id, String name, String wkn) {
        return new Instrument(id, name, "Demo Stuttgart", "EUR", "", wkn, BigDecimal.ONE, List.of(TradingFixtures.VENUE), "",
                "Optionsschein", TradingFixtures.ISSUER);
    }

    // ── Instruments and listings ────────────────────────────────

    /**
     * List a further synthetic instrument: it is found by the search and gets its own seeded
     * price walk around {@code open}. An id that is already known is left as it is.
     */
    public void list(Instrument instrument, String open, String halfSpread) {
        if (BASE.containsKey(instrument.id()) || listedBase.putIfAbsent(instrument.id(), new String[] {open, halfSpread}) != null) return;
        listed.add(instrument);
    }

    /** Give an instrument its own daily prices and trading hours instead of the seeded walk; see {@link Course}. */
    public void course(String instrumentId, Course course) {
        courses.put(instrumentId, course);
    }

    /** Lay a course over the walk of an instrument; see {@link DayShape}. */
    public void shape(String instrumentId, DayShape shape) {
        shapes.put(instrumentId, shape);
    }

    private List<Instrument> instruments() {
        if (listed.isEmpty()) return INSTRUMENTS;
        List<Instrument> all = new ArrayList<>(INSTRUMENTS);
        all.addAll(listed);
        return all;
    }

    private String[] base(String instrumentId) {
        String[] fixed = BASE.get(instrumentId);
        if (fixed != null) return fixed;
        return listedBase.getOrDefault(instrumentId, new String[] {"1", "0.01"});
    }

    @Override public List<Instrument> search(String query) {
        check();
        String term = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        if (term.isEmpty()) return List.of();
        return instruments().stream().filter(instrument -> (instrument.name() + " " + instrument.id() + " " + instrument.wkn() + " "
                + instrument.symbol()).toLowerCase(Locale.ROOT).contains(term)).toList();
    }

    @Override public Optional<Instrument> resolve(String instrumentId) {
        check();
        return instruments().stream().filter(instrument -> instrument.id().equals(instrumentId)).findFirst();
    }

    @Override public List<Listing> findListings(Instrument instrument) {
        check();
        return instrument.exchangeIds().stream().map(exchange -> listing(instrument, exchange)).toList();
    }

    public static Listing listing(Instrument instrument, String exchangeId) {
        String venue = switch (exchangeId) {
            case "XETRA" -> "Demo Xetra";
            case DELAYED_VENUE -> "Demo Frankfurt";
            case QUIET_VENUE -> "Demo Tradegate";
            case FX_VENUE -> "Demo Devisen";
            case "NYSE" -> "Demo NYSE";
            case "NASDAQ" -> "Demo Nasdaq";
            default -> "Demo Stuttgart";
        };
        return new Listing(new ListingId(instrument.id() + "." + exchangeId), instrument.id(), exchangeId, venue,
                instrument.currency(), BigDecimal.ONE);
    }

    // ── Quotes ──────────────────────────────────────────────────

    @Override public MarketDataSnapshot load(Listing listing) {
        check();
        MarketDataSnapshot scripted = scriptedQuotes.get(listing.id().value());
        return scripted != null ? scripted : generated(listing);
    }

    @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
        check();
        QuoteReader reader = new QuoteReader(listing, onSnapshot, onError);
        quoteReaders.add(reader);
        onSnapshot.accept(load(listing));
        return () -> quoteReaders.remove(reader);
    }

    /** Set bid and ask of a listing as of now and deliver them to every reader; last follows the bid. */
    public void quote(Listing listing, String bid, String ask) {
        Instant now = clock.instant();
        quote(new MarketDataSnapshot(listing, "realtime",
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(bid), BigDecimal.valueOf(5000), now)),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(bid), BigDecimal.valueOf(5000), now)),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(ask), BigDecimal.valueOf(5000), now)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), now));
    }

    /** Script a complete quote and deliver it. */
    public void quote(MarketDataSnapshot snapshot) {
        scriptedQuotes.put(snapshot.listing().id().value(), snapshot);
        for (QuoteReader reader : quoteReaders) {
            if (reader.listing().id().equals(snapshot.listing().id())) reader.onSnapshot().accept(snapshot);
        }
    }

    /** Deliver the current quotes and histories again, e.g. after the clock moved. */
    public void tick() {
        if (down) return;
        for (QuoteReader reader : quoteReaders) reader.onSnapshot().accept(load(reader.listing()));
        for (HistoryReader reader : historyReaders) reader.onSnapshot().accept(load(reader.listing(), reader.request()));
    }

    /** Number of quote and history streams readers currently hold. */
    public int openStreams() {
        return quoteReaders.size() + historyReaders.size();
    }

    private MarketDataSnapshot generated(Listing listing) {
        Instant now = clock.instant();
        Course course = courses.get(listing.instrumentId());
        DemoSession session = course == null ? null : DemoSession.last(course, shapes.get(listing.instrumentId()), now);
        BigDecimal middle = session == null ? priceAt(listing.instrumentId(), now) : scaled(session.price(now), 2);
        BigDecimal half = new BigDecimal(base(listing.instrumentId())[1]);
        boolean quiet = listing.exchangeId().equals(QUIET_VENUE);
        Instant time = quiet ? now.minus(Duration.ofMinutes(30)) : session != null && now.isAfter(session.closes()) ? session.closes() : now;
        String quality = listing.exchangeId().equals(DELAYED_VENUE) ? "delayed" : "realtime";
        BigDecimal size = BigDecimal.valueOf(5000);
        return new MarketDataSnapshot(listing, quality,
                Optional.of(new MarketDataSnapshot.Quote(middle, BigDecimal.valueOf(100), time)),
                Optional.of(new MarketDataSnapshot.Quote(middle.subtract(half), size, time)),
                Optional.of(new MarketDataSnapshot.Quote(middle.add(half), size, time)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), now);
    }

    // ── History ─────────────────────────────────────────────────

    @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
        check();
        List<Candle> scripted = scriptedHistory.get(new HistoryKey(listing.id().value(), request.period()));
        List<Candle> candles = scripted != null ? scripted : generated(listing, request);
        return new HistoricalDataSnapshot(listing, request.period(), candles, null, null);
    }

    @Override public Subscription subscribe(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> onSnapshot,
                                            Consumer<Throwable> onError) {
        check();
        HistoryReader reader = new HistoryReader(listing, request, onSnapshot, onError);
        historyReaders.add(reader);
        onSnapshot.accept(load(listing, request));
        return () -> historyReaders.remove(reader);
    }

    /** Script the candles of a listing and interval and deliver them to every reader. */
    public void history(Listing listing, AggregationPeriod period, List<Candle> candles) {
        scriptedHistory.put(new HistoryKey(listing.id().value(), period), List.copyOf(candles));
        for (HistoryReader reader : historyReaders) {
            if (reader.listing().id().equals(listing.id()) && reader.request().period() == period) {
                reader.onSnapshot().accept(load(listing, reader.request()));
            }
        }
    }

    private List<Candle> generated(Listing listing, HistoryRequest request) {
        Instant now = clock.instant();
        Course course = courses.get(listing.instrumentId());
        if (course != null) return DemoSession.candles(course, shapes.get(listing.instrumentId()), request, now);
        LocalDate today = now.atZone(ZONE).toLocalDate();
        LocalDate first = request.startDate().isBefore(ANCHOR) ? ANCHOR : request.startDate();
        Map<LocalDate, BigDecimal[]> days = days(listing.instrumentId(), today);
        List<Candle> candles = new ArrayList<>();
        Duration step = BarSeries.nominal(request.period());
        for (Map.Entry<LocalDate, BigDecimal[]> day : days.entrySet()) {
            if (day.getKey().isBefore(first)) continue;
            BigDecimal[] ohlc = day.getValue();
            Instant open = day.getKey().atTime(LocalTime.of(9, 0)).atZone(ZONE).toInstant();
            Instant close = day.getKey().atTime(LocalTime.of(17, 30)).atZone(ZONE).toInstant();
            if (open.isAfter(now)) break;
            if (request.period() == AggregationPeriod.ONE_DAY) {
                // The running day shows what has happened so far.
                BigDecimal last = now.isBefore(close) ? intraday(listing.instrumentId(), ohlc, open, close, now) : ohlc[3];
                DayShape shape = shapes.get(listing.instrumentId());
                long volume = shape == null ? 100_000L : shape.volume(day.getKey(), today);
                candles.add(new Candle(open, ohlc[0], ohlc[1].max(last), ohlc[2].min(last), last, volume));
                continue;
            }
            // Keep intraday history small: the last ten trading days are enough for every demo.
            if (day.getKey().isBefore(today.minusDays(14))) continue;
            for (Instant start = open; start.isBefore(close) && !start.isAfter(now); start = start.plus(step)) {
                Instant end = start.plus(step).isAfter(now) ? now : start.plus(step);
                BigDecimal from = intraday(listing.instrumentId(), ohlc, open, close, start);
                BigDecimal to = intraday(listing.instrumentId(), ohlc, open, close, end.isAfter(close) ? close : end);
                candles.add(new Candle(start, from, from.max(to), from.min(to), to, 1_000L));
            }
        }
        return candles;
    }

    /** Open, high, low, close per trading day from the anchor up to {@code until}: a seeded walk per instrument. */
    private Map<LocalDate, BigDecimal[]> days(String instrumentId, LocalDate until) {
        Map<LocalDate, BigDecimal[]> days = new LinkedHashMap<>();
        String[] base = base(instrumentId);
        boolean derivative = base[1].equals("0.01") && new BigDecimal(base[0]).compareTo(BigDecimal.TEN) < 0;
        int scale = instrumentId.equals("DEMO-EURUSD") ? 4 : 2;
        double start = Double.parseDouble(base[0]);
        double close = start;
        Random random = new Random(instrumentId.hashCode());
        for (LocalDate day = ANCHOR; !day.isAfter(until); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            double open = close;
            double move = (random.nextDouble() - 0.5) * (derivative ? 0.04 : 0.016);
            // Pull the walk back towards its start so prices stay in a plausible range for years.
            close = Math.max(start * 0.4, open * (1 + move) + (start - open) * 0.02);
            if (instrumentId.equals("DEMO-EURUSD")) close = start;
            double high = Math.max(open, close) * 1.003;
            double low = Math.min(open, close) * 0.997;
            DayShape shape = shapes.get(instrumentId);
            double factor = shape == null ? 1 : shape.factor(day, until);
            days.put(day, new BigDecimal[] {scaled(open * factor, scale), scaled(high * factor, scale), scaled(low * factor, scale),
                    scaled(close * factor, scale)});
        }
        return days;
    }

    /**
     * Price inside a session: a straight path from open to close. An instrument marked as
     * {@link #lively(String) lively} swings around that path, each day differently, and still
     * opens and closes at the day's figures.
     */
    private BigDecimal intraday(String instrumentId, BigDecimal[] ohlc, Instant open, Instant close, Instant at) {
        if (!at.isAfter(open)) return ohlc[0];
        if (!at.isBefore(close)) return ohlc[3];
        double fraction = (double) Duration.between(open, at).toSeconds() / Duration.between(open, close).toSeconds();
        BigDecimal straight = ohlc[0].add(ohlc[3].subtract(ohlc[0]).multiply(BigDecimal.valueOf(fraction)));
        if (lively.contains(instrumentId)) {
            Random random = new Random(instrumentId.hashCode() * 31L + open.getEpochSecond() / 86_400);
            double swing = 0;
            for (int wave = 1; wave <= 4; wave++) {
                swing += (random.nextDouble() - 0.5) / wave * Math.sin(Math.PI * fraction * (wave + 1) + random.nextDouble() * Math.PI);
            }
            // Zero at the open and at the close, at most about half a percent in between.
            swing *= Math.sin(Math.PI * fraction) * 0.012;
            straight = straight.multiply(BigDecimal.valueOf(1 + swing));
        }
        return straight.setScale(ohlc[0].scale(), RoundingMode.HALF_EVEN);
    }

    /** Let an instrument swing inside the session instead of moving in a straight line. */
    public void lively(String instrumentId) {
        lively.add(instrumentId);
    }

    private BigDecimal priceAt(String instrumentId, Instant at) {
        LocalDate today = at.atZone(ZONE).toLocalDate();
        Map<LocalDate, BigDecimal[]> days = days(instrumentId, today);
        BigDecimal[] latest = null;
        LocalDate latestDay = null;
        for (Map.Entry<LocalDate, BigDecimal[]> day : days.entrySet()) {
            latest = day.getValue();
            latestDay = day.getKey();
        }
        if (latest == null) return new BigDecimal(base(instrumentId)[0]);
        Instant open = latestDay.atTime(LocalTime.of(9, 0)).atZone(ZONE).toInstant();
        Instant close = latestDay.atTime(LocalTime.of(17, 30)).atZone(ZONE).toInstant();
        return intraday(instrumentId, latest, open, close, at);
    }

    private static BigDecimal scaled(double value, int scale) {
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_EVEN);
    }

    // ── Outages ─────────────────────────────────────────────────

    /** Break every running stream as a lost connection would, and fail every call until {@link #restore()}. */
    public void outage() {
        down = true;
        IllegalStateException failure = new IllegalStateException("Demo-Verbindung getrennt.");
        List<QuoteReader> quotes = List.copyOf(quoteReaders);
        List<HistoryReader> histories = List.copyOf(historyReaders);
        quoteReaders.clear();
        historyReaders.clear();
        quotes.forEach(reader -> reader.onError().accept(failure));
        histories.forEach(reader -> reader.onError().accept(failure));
    }

    public void restore() {
        down = false;
    }

    private void check() {
        if (down) throw new IllegalStateException("Demo-Verbindung getrennt.");
    }
}
