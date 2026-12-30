package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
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
import com.aresstack.aitrader.domain.TradeTick;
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
 * quote is half an hour old, so quote quality and source selection can be exercised offline. Two
 * more follow the home exchange in euro, each with its own hours, spread and sizes: an exchange that
 * trades until the late evening and the direct trade with a bank. So it matters where an order goes.
 */
public final class DemoMarket implements InstrumentSearchPort, ListingPort, MarketDataPort, HistoricalDataPort {
    public static final String DELAYED_VENUE = "DEMO-FRA";
    public static final String QUIET_VENUE = "DEMO-TGT";
    public static final String FX_VENUE = "DEMO-FX";
    /** An exchange that trades from early morning to late evening, in euro whatever a share is quoted in at home. */
    public static final String EVENING_VENUE = "DEMO-GTX";
    /** The trade with a bank instead of at an exchange: for a product with its issuer, for a share with an invented partner of the broker. */
    public static final String DIRECT_VENUE = "DEMO-LT";
    /** The bank that quotes the shares. */
    public static final String PARTNER_BANK = "Musterbank";
    /** A venue across the ocean: another time zone, a session that begins in the afternoon here, and trading before and after it. */
    public static final String US_VENUE = "DEMO-NYS";
    public static final Instrument UNDERLYING = new Instrument("DEMO-A", "Demo Industrie AG", "Demo Xetra", "EUR", "", "DEMOA1",
            BigDecimal.ONE, List.of("XETRA", DELAYED_VENUE, QUIET_VENUE, EVENING_VENUE, DIRECT_VENUE), "DMA", "Aktie");
    public static final Instrument US_UNDERLYING = new Instrument("DEMO-US", "Demo US Corp", "Demo Xetra", "USD", "", "DEMOU1",
            BigDecimal.ONE, List.of("XETRA", US_VENUE, EVENING_VENUE, DIRECT_VENUE), "DMU", "Aktie");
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

    /**
     * Trading hours of a venue in its own zone. Between {@code early} and {@code open} and between
     * {@code close} and {@code late} a few pieces change hands around the last regular price.
     */
    private record Session(ZoneId zone, LocalTime early, LocalTime open, LocalTime close, LocalTime late) {
        Instant at(LocalDate day, LocalTime time) {
            return day.atTime(time).atZone(zone).toInstant();
        }
    }

    private static final Session BERLIN_DAY = new Session(ZONE, LocalTime.of(9, 0), LocalTime.of(9, 0), LocalTime.of(17, 30), LocalTime.of(17, 30));
    private static final Session NEW_YORK_DAY = new Session(ZoneId.of("America/New_York"), LocalTime.of(7, 0), LocalTime.of(9, 30),
            LocalTime.of(16, 0), LocalTime.of(18, 0));
    /** The hours of the venues beside the home exchange. */
    private static final Session LONG_DAY = new Session(ZONE, LocalTime.of(7, 30), LocalTime.of(7, 30), LocalTime.of(22, 0), LocalTime.of(22, 0));
    /** How much wider a product is quoted while the exchange of what it follows is closed: the issuer cannot hedge it there then. */
    private static final double WIDER_WITHOUT_HOME = 2.5;

    private static Session session(String exchangeId) {
        return US_VENUE.equals(exchangeId) ? NEW_YORK_DAY : BERLIN_DAY;
    }

    private static final LocalDate ANCHOR = LocalDate.of(2025, 1, 1);
    /** How far daily prices reach back before the anchor, for whoever looks back over years. */
    private static final LocalDate EARLIEST = ANCHOR.minusYears(10);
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
    /** The walks up to a day; they are the same however often they are asked for. */
    private final Map<String, Walk> walks = new ConcurrentHashMap<>();
    /** Finished days of the products looked at last, which never change until the next day. */
    private final Map<String, FinishedDays> finished = java.util.Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, FinishedDays> eldest) {
            return size() > 60;
        }
    });
    private volatile DemoProducts products = DemoProducts.NONE;
    private final Map<String, Double> euros = new ConcurrentHashMap<>();
    private final Map<String, DemoSession> sessions = new ConcurrentHashMap<>();
    private final DemoTape tape = new DemoTape(this);
    private volatile boolean down;

    private record Walk(LocalDate until, LocalDate session, Map<LocalDate, BigDecimal[]> days) {
    }

    private record FinishedDays(LocalDate today, Map<LocalDate, Candle> candles) {
    }

    /**
     * A course laid over an instrument's seeded walk, e.g. a long rise with a setback at the end,
     * so that a screener or a strategy finds its pattern in the demo data. It applies to quotes and
     * to every history alike.
     */
    public interface DayShape {
        /** Factor on all prices of {@code day}, seen from {@code today}, the last day on which the exchange has opened. */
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
        return new Instrument(id, name, "Demo Stuttgart", "EUR", "", wkn, BigDecimal.ONE, List.of(TradingFixtures.VENUE, DIRECT_VENUE), "",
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
        tape.forget();
    }

    /** Lay a course over the walk of an instrument; see {@link DayShape}. */
    public void shape(String instrumentId, DayShape shape) {
        shapes.put(instrumentId, shape);
        walks.clear();
        sessions.clear();
        finished.clear();
        tape.forget();
    }

    /** Add products whose prices follow from the listed instruments; they are found by their exact key only. */
    public void products(DemoProducts source) {
        products = source == null ? DemoProducts.NONE : source;
        finished.clear();
        tape.forget();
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
        List<Instrument> hits = new ArrayList<>(instruments().stream().filter(instrument -> (instrument.name() + " " + instrument.id() + " "
                + instrument.wkn() + " " + instrument.symbol()).toLowerCase(Locale.ROOT).contains(term)).toList());
        products.find(term).map(DemoProducts.Product::instrument)
                .filter(product -> hits.stream().noneMatch(hit -> hit.id().equals(product.id()))).ifPresent(hits::add);
        return List.copyOf(hits);
    }

    @Override public Optional<Instrument> resolve(String instrumentId) {
        check();
        Optional<Instrument> known = instruments().stream().filter(instrument -> instrument.id().equals(instrumentId)).findFirst();
        return known.isPresent() ? known : product(instrumentId).map(DemoProducts.Product::instrument);
    }

    /** Whether an instrument is a product that follows another one; its issuer quotes it, no order of another investor waits there. */
    public boolean quotedByIssuer(String instrumentId) {
        return product(instrumentId).isPresent() || List.of(PRODUCT, SECOND_PRODUCT, USD_PRODUCT, TURBO, TWIN_PRODUCT).stream().anyMatch(known -> known.id().equals(instrumentId));
    }

    /** The product with exactly this id; a key that merely names its WKN or ISIN is none. */
    private Optional<DemoProducts.Product> product(String instrumentId) {
        return products.find(instrumentId).filter(product -> product.instrument().id().equals(instrumentId));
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
            case US_VENUE -> "Demo New York";
            case "NYSE" -> "Demo NYSE";
            case "NASDAQ" -> "Demo Nasdaq";
            case EVENING_VENUE -> "Demo gettex";
            case DIRECT_VENUE -> instrument.issuer().isBlank() ? PARTNER_BANK : instrument.issuer();
            default -> "Demo Stuttgart";
        };
        return new Listing(new ListingId(instrument.id() + "." + exchangeId), instrument.id(), exchangeId, venue,
                beside(exchangeId) ? "EUR" : instrument.currency(), BigDecimal.ONE);
    }

    /** Whether a venue has no prices of its own but follows the home exchange. */
    private static boolean beside(String exchangeId) {
        return EVENING_VENUE.equals(exchangeId) || DIRECT_VENUE.equals(exchangeId);
    }

    // ── Quotes ──────────────────────────────────────────────────

    @Override public MarketDataSnapshot load(Listing listing) {
        check();
        MarketDataSnapshot scripted = scriptedQuotes.get(listing.id().value());
        return scripted != null ? scripted : generated(listing, clock.instant());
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

    /** Let the invented course of a listing go on after a scripted quote. */
    public void release(Listing listing) {
        if (scriptedQuotes.remove(listing.id().value()) == null || down) return;
        MarketDataSnapshot goesOn = generated(listing, clock.instant());
        for (QuoteReader reader : quoteReaders) {
            if (reader.listing().id().equals(listing.id())) reader.onSnapshot().accept(goesOn);
        }
    }

    /** Script a complete quote and deliver it. */
    public void quote(MarketDataSnapshot snapshot) {
        scriptedQuotes.put(snapshot.listing().id().value(), snapshot);
        for (QuoteReader reader : quoteReaders) {
            if (reader.listing().id().equals(snapshot.listing().id())) reader.onSnapshot().accept(snapshot);
        }
    }

    /** Whether the quote of a listing was scripted instead of made up. */
    public boolean scripted(Listing listing) {
        return scriptedQuotes.containsKey(listing.id().value());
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

    private MarketDataSnapshot generated(Listing listing, Instant now) {
        Optional<DemoProducts.Product> product = product(listing.instrumentId());
        if (product.isPresent()) return followed(product.get(), listing, now);
        if (beside(listing.exchangeId())) return besideQuote(listing, now);
        Session hours = session(listing.exchangeId());
        Course course = courses.get(listing.instrumentId());
        // What such a venue says now was so a while ago.
        Instant seen = now.minus(late(listing));
        DemoSession session = course == null ? null : DemoSession.last(course, shapes.get(listing.instrumentId()), seen);
        BigDecimal middle = session == null ? priceAt(listing.instrumentId(), hours, seen) : scaled(session.price(seen), 2);
        BigDecimal half = new BigDecimal(base(listing.instrumentId())[1]);
        // After the last bell nobody quotes any more: at night bid and ask are those of the evening before.
        Instant time = session == null ? quoted(listing.exchangeId(), seen) : seen.isAfter(session.closes()) ? session.closes() : seen;
        boolean quiet = listing.exchangeId().equals(QUIET_VENUE), delayed = listing.exchangeId().equals(DELAYED_VENUE);
        String quality = delayed ? "delayed" : "realtime";
        // Away from the home exchange fewer pieces wait, and further apart.
        if (delayed || quiet) half = half.multiply(BigDecimal.valueOf(delayed ? 3 : 2));
        BigDecimal size = BigDecimal.valueOf(delayed ? 800 : quiet ? 1_500 : 5_000);
        return new MarketDataSnapshot(listing, quality,
                Optional.of(new MarketDataSnapshot.Quote(middle, BigDecimal.valueOf(100), session == null ? lastTrade(hours, time) : time)),
                Optional.of(new MarketDataSnapshot.Quote(middle.subtract(half), size, time)),
                Optional.of(new MarketDataSnapshot.Quote(middle.add(half), size, time)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), now);
    }

    /**
     * When a venue last quoted, seen from a moment. The venues beside the home exchange go on until the late evening although hardly
     * anybody trades there then, and currencies are quoted around the clock.
     */
    private static Instant quoted(String exchangeId, Instant now) {
        return switch (exchangeId) {
            case FX_VENUE -> now;
            case DELAYED_VENUE, QUIET_VENUE -> lastTrade(LONG_DAY, now);
            default -> lastTrade(session(exchangeId), now);
        };
    }

    /** How old the prices and trades of a venue are when they arrive: one tells of them later, at another one nobody has dealt for a while. */
    public static Duration late(Listing listing) {
        return switch (listing.exchangeId()) {
            case DELAYED_VENUE -> Duration.ofMinutes(15);
            case QUIET_VENUE -> Duration.ofMinutes(30);
            default -> Duration.ZERO;
        };
    }

    // ── Products that follow the listed instruments ─────────────

    private MarketDataSnapshot followed(DemoProducts.Product product, Listing listing, Instant now) {
        DemoProducts.End end = product.end().filter(moment -> !moment.at().isAfter(now)).orElse(null);
        // The issuer goes home in the evening, and with it the exchange that lives on its prices. Its own are a little closer than those there.
        boolean direct = listing.exchangeId().equals(DIRECT_VENUE);
        Instant time = end != null ? end.at() : lastTrade(LONG_DAY, now);
        double middle = end != null ? end.price() : product.prices(new double[] {level(product.parts(), time)}, tradingDay(product.parts(), time))[0];
        double half = end != null ? -1 : halfSpread(product, middle, time) * (direct ? 0.75 : 1);
        // Nobody deals at night either: the last trade is one of the day before, so a chart keeps showing that day.
        Optional<MarketDataSnapshot.Quote> last = Optional.of(new MarketDataSnapshot.Quote(onGrid(middle), BigDecimal.valueOf(100), time));
        Optional<MarketDataSnapshot.Quote> bid = Optional.empty();
        Optional<MarketDataSnapshot.Quote> ask = Optional.empty();
        if (half >= 0) {
            BigDecimal[] both = bidAsk(middle, half);
            BigDecimal size = BigDecimal.valueOf(direct ? 10_000 : 5_000);
            bid = Optional.of(new MarketDataSnapshot.Quote(both[0], size, time));
            ask = Optional.of(new MarketDataSnapshot.Quote(both[1], size, time));
        }
        return new MarketDataSnapshot(listing, "realtime", last, bid, ask, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), now);
    }

    /** Half the spread the issuer makes at a moment: wider while the exchange of what the product follows is closed; negative for one that is not for sale. */
    public double halfSpread(DemoProducts.Product product, double middle, Instant at) {
        double usual = product.halfSpread(middle);
        return usual <= 0 || open(product.parts(), at) ? usual : usual * WIDER_WITHOUT_HOME;
    }

    /**
     * How far bid and ask lay apart on the day before, two hours after the bell at the home exchange, in percent of the price: what
     * a program that was running then would have seen. Empty for a listing without both sides.
     */
    public Optional<BigDecimal> usualSpread(Listing listing) {
        Map<String, Double> parts = product(listing.instrumentId()).map(DemoProducts.Product::parts).orElse(Map.of(listing.instrumentId(), 1.0));
        Session home = hours(parts);
        LocalDate before = weekday(LocalDate.ofInstant(clock.instant(), home.zone()).minusDays(1));
        MarketDataSnapshot then = generated(listing, home.at(before, home.open()).plus(Duration.ofHours(2)));
        return then.bid().flatMap(bid -> then.ask().flatMap(ask -> SpreadMemory.percent(bid, ask)));
    }

    /** Whether the exchange on which the members of a sum are at home trades at a moment. */
    public boolean open(Map<String, Double> parts, Instant at) {
        Session session = hours(parts);
        LocalDate day = at.atZone(session.zone()).toLocalDate();
        return tradingDay(parts, at).equals(day) && !at.isBefore(session.at(day, session.open())) && at.isBefore(session.at(day, session.close()));
    }

    // ── Venues beside the home exchange ─────────────────────────

    /** The euro price at a venue beside the home exchange: that one's, and while it is closed a slow swing around its last. */
    private double beside(Listing listing, Instant at) {
        String id = listing.instrumentId();
        Map<String, Double> one = Map.of(id, 1.0);
        double minutes = at.getEpochSecond() / 60.0 + Math.floorMod(listing.id().value().hashCode(), 97);
        // Each venue is a hair dearer or cheaper than the home exchange, now the one and now the other.
        double apart = 0.00025 * Math.sin(minutes / 11);
        if (!open(one, at)) apart += 0.0022 * Math.sin(minutes / 43) + 0.0011 * Math.sin(minutes / 13);
        return level(one, at) * euroPer(id) * (1 + apart);
    }

    /** Euro per unit of the currency an instrument is quoted in at home. */
    private double euroPer(String instrumentId) {
        return euros.computeIfAbsent(instrumentId, id -> instruments().stream()
                .anyMatch(instrument -> instrument.id().equals(id) && instrument.currency().equals("USD")) ? 1 / Double.parseDouble(TradingFixtures.USD_PER_EUR) : 1);
    }

    private MarketDataSnapshot besideQuote(Listing listing, Instant now) {
        Instant time = lastTrade(LONG_DAY, now);
        boolean direct = listing.exchangeId().equals(DIRECT_VENUE);
        double middle = beside(listing, time);
        double half = Math.max(Double.parseDouble(base(listing.instrumentId())[1]) * euroPer(listing.instrumentId()), middle * 0.0002) * (direct ? 1.5 : 2);
        if (!open(Map.of(listing.instrumentId(), 1.0), time)) half *= WIDER_WITHOUT_HOME;
        BigDecimal[] both = bidAsk(middle, half);
        long turn = time.getEpochSecond() / 20 + listing.id().value().hashCode();
        // A bank trades large numbers of a cheap share and few of a dear one.
        long most = Math.max(20, Math.round((direct ? 60_000 : 25_000) / middle / 10) * 10);
        return new MarketDataSnapshot(listing, "realtime",
                Optional.of(new MarketDataSnapshot.Quote(cents(middle), BigDecimal.valueOf(10 + 10 * Math.floorMod(turn * 7, 9)), time)),
                Optional.of(new MarketDataSnapshot.Quote(both[0], BigDecimal.valueOf(direct ? most : most * (3 + Math.floorMod(turn * 5, 8)) / 10), time)),
                Optional.of(new MarketDataSnapshot.Quote(both[1], BigDecimal.valueOf(direct ? most : most * (3 + Math.floorMod(turn * 3, 8)) / 10), time)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), now);
    }

    /**
     * The candles of a venue beside the home exchange: days as at home but in euro, going on until the evening; shorter
     * ones over its own long day. An exchange there turns over a small part of the pieces, and a bank reports none.
     */
    private List<Candle> besideCandles(Listing listing, HistoryRequest request, Instant now) {
        Instrument instrument = resolve(listing.instrumentId()).orElseThrow();
        boolean direct = listing.exchangeId().equals(DIRECT_VENUE);
        double euro = euroPer(listing.instrumentId());
        List<Candle> candles = new ArrayList<>();
        if (request.period() == AggregationPeriod.ONE_DAY) {
            Instant latest = lastTrade(LONG_DAY, now);
            for (Candle day : generated(listing(instrument, instrument.exchangeIds().getFirst()), request)) {
                boolean running = day.time().atZone(ZONE).toLocalDate().equals(latest.atZone(ZONE).toLocalDate());
                BigDecimal close = cents(running ? beside(listing, latest) : day.close().doubleValue() * euro);
                candles.add(new Candle(day.time(), cents(day.open().doubleValue() * euro), cents(day.high().doubleValue() * euro).max(close),
                        cents(day.low().doubleValue() * euro).min(close), close, direct ? 0L : wholeDay(listing, day.time().atZone(ZONE).toLocalDate(), running ? latest : null)));
            }
            return candles;
        }
        Duration step = BarSeries.nominal(request.period());
        LocalDate today = now.atZone(ZONE).toLocalDate();
        LocalDate day = request.startDate().isBefore(today.minusDays(14)) ? today.minusDays(14) : request.startDate();
        for (; !day.isAfter(today); day = day.plusDays(1)) {
            if (!weekday(day).equals(day)) continue;
            Instant close = LONG_DAY.at(day, LONG_DAY.close());
            DemoTape.Quiet quiet = quiet(listing, day);
            for (Instant start = LONG_DAY.at(day, LONG_DAY.open()); start.isBefore(close) && !start.isAfter(now); start = start.plus(step)) {
                if (request.start() != null && start.isBefore(request.start())) continue;
                Instant until = start.plus(step).isAfter(now) ? now : start.plus(step);
                BigDecimal from = cents(beside(listing, start));
                BigDecimal to = cents(beside(listing, until.isAfter(close) ? close : until));
                candles.add(new Candle(start, from, from.max(to), from.min(to), to, quiet == null ? 0L : DemoTape.pieces(listing, quiet, start, until)));
            }
        }
        return candles;
    }

    private static BigDecimal cents(double price) {
        return scaled(price, 2);
    }

    /** The hours in which the members of a sum are traded. */
    private Session hours(Map<String, Double> parts) {
        for (String id : parts.keySet()) {
            Course course = courses.get(id);
            if (course != null) return new Session(course.zone(), course.open(), course.open(), course.close(), course.close());
        }
        return BERLIN_DAY;
    }

    /** The price of a sum of listed instruments, e.g. a share or an index, at an instant. */
    public double level(Map<String, Double> parts, Instant at) {
        check();
        double sum = 0;
        for (Map.Entry<String, Double> part : parts.entrySet()) {
            Course course = courses.get(part.getKey());
            DemoSession session = course == null ? null : session(part.getKey(), course, at);
            sum += part.getValue() * (session == null ? priceAt(part.getKey(), BERLIN_DAY, at).doubleValue() : session.price(at));
        }
        return sum;
    }

    /** The newest session of an instrument that had begun at an instant; the last one asked for is kept. */
    private DemoSession session(String instrumentId, Course course, Instant at) {
        DemoSession known = sessions.get(instrumentId);
        if (known != null && known.current(at)) return known;
        DemoSession session = DemoSession.last(course, shapes.get(instrumentId), at);
        if (session != null) sessions.put(instrumentId, session);
        return session;
    }

    /**
     * Open, high, low and close per trading day of a sum of listed instruments, from the first day
     * of the demo market to today. The highs of several members do not fall on the same moment, so
     * the sum of more than one shows the range between its open and its close.
     */
    public Map<LocalDate, double[]> course(Map<String, Double> parts) {
        check();
        LocalDate today = tradingDay(parts, clock.instant());
        Map<LocalDate, double[]> course = new LinkedHashMap<>();
        for (Map.Entry<String, Double> part : parts.entrySet()) {
            double pieces = part.getValue();
            Course own = courses.get(part.getKey());
            if (own == null) {
                for (Map.Entry<LocalDate, BigDecimal[]> day : days(part.getKey(), today).entrySet()) {
                    BigDecimal[] ohlc = day.getValue();
                    add(course, day.getKey(), pieces, ohlc[0].doubleValue(), ohlc[1].doubleValue(), ohlc[2].doubleValue(), ohlc[3].doubleValue());
                }
            } else {
                for (Course.Day day : own.days(ANCHOR, today)) add(course, day.day(), pieces, day.open(), day.high(), day.low(), day.close());
            }
        }
        if (parts.size() > 1) course.values().forEach(DemoMarket::betweenOpenAndClose);
        return course;
    }

    private static void add(Map<LocalDate, double[]> course, LocalDate day, double pieces, double... ohlc) {
        double[] sum = course.computeIfAbsent(day, ignored -> new double[4]);
        for (int i = 0; i < 4; i++) sum[i] += pieces * ohlc[i];
    }

    private static void betweenOpenAndClose(double[] ohlc) {
        ohlc[1] = Math.max(ohlc[0], ohlc[3]);
        ohlc[2] = Math.min(ohlc[0], ohlc[3]);
    }

    /** The day whose prices of a sum are current at an instant: that of the newest session, before the first bell the one before. */
    public LocalDate tradingDay(Map<String, Double> parts, Instant at) {
        for (String id : parts.keySet()) {
            Course course = courses.get(id);
            DemoSession session = course == null ? null : session(id, course, at);
            if (session != null) return session.day();
        }
        return weekday(at.atZone(ZONE).toLocalDate());
    }

    private static LocalDate weekday(LocalDate day) {
        LocalDate latest = day;
        while (latest.getDayOfWeek() == DayOfWeek.SATURDAY || latest.getDayOfWeek() == DayOfWeek.SUNDAY) latest = latest.minusDays(1);
        return latest;
    }

    /** The moment of a day on which a sum of listed instruments first reached a level, or came closest to it. */
    public Instant reached(Map<String, Double> parts, LocalDate day, double level, boolean falling) {
        Session session = hours(parts);
        Instant close = session.at(day, session.close());
        Instant closest = close;
        double nearest = Double.MAX_VALUE;
        for (Instant at = session.at(day, session.open()); !at.isAfter(close); at = at.plus(Duration.ofMinutes(2))) {
            double price = level(parts, at);
            double away = falling ? price - level : level - price;
            if (away <= 0) return at;
            if (away < nearest) {
                nearest = away;
                closest = at;
            }
        }
        return closest;
    }

    /** The end of the trading hours of a sum of listed instruments on a day. */
    public Instant close(Map<String, Double> parts, LocalDate day) {
        Session session = hours(parts);
        return session.at(day, session.close());
    }

    /** A price on the grid of the demo venues: tenths of a cent below 1 EUR, cents below 100 EUR, five cents above. */
    public static BigDecimal onGrid(double price) {
        return rounded(Math.max(price, 0.001), RoundingMode.HALF_EVEN);
    }

    /** Bid and ask around a middle price, on the price grid and never equal. */
    public static BigDecimal[] bidAsk(double middle, double half) {
        BigDecimal bid = rounded(Math.max(middle - half, 0.001), RoundingMode.FLOOR);
        BigDecimal ask = rounded(Math.max(middle + half, 0.002), RoundingMode.CEILING);
        if (bid.signum() <= 0) bid = new BigDecimal("0.001");
        return new BigDecimal[] {bid, ask.compareTo(bid) > 0 ? ask : ask.add(step(ask.doubleValue()))};
    }

    private static BigDecimal rounded(double price, RoundingMode mode) {
        BigDecimal step = step(price);
        // Twelve digits first, so 0.3 stays 0.3 and is not rounded to the next step by its last binary digits.
        BigDecimal steps = BigDecimal.valueOf(price).round(new java.math.MathContext(12)).divide(step, 0, mode);
        return steps.multiply(step).setScale(step.scale(), RoundingMode.UNNECESSARY);
    }

    /** The distance between two prices next to each other on the grid of the demo venues. */
    public static BigDecimal step(BigDecimal price) {
        return step(price.doubleValue());
    }

    private static BigDecimal step(double price) {
        return new BigDecimal(price < 1 ? "0.001" : price < 100 ? "0.01" : "0.05");
    }

    /** The candles of a product: its price at the open, high, low and close of what it depends on. They stop when the product ends. */
    private List<Candle> followed(DemoProducts.Product product, HistoryRequest request) {
        Instant now = clock.instant();
        LocalDate today = now.atZone(ZONE).toLocalDate();
        LocalDate first = request.startDate().isBefore(product.since()) ? product.since() : request.startDate();
        Map<String, Double> parts = product.parts();
        Session session = hours(parts);
        DemoProducts.End end = product.end().orElse(null);
        Listing exchange = listing(product.instrument(), TradingFixtures.VENUE);
        List<Candle> candles = new ArrayList<>();
        Duration step = BarSeries.nominal(request.period());
        FinishedDays known = finished.get(product.instrument().id());
        if (known == null || !known.today().equals(today)) {
            known = new FinishedDays(today, new ConcurrentHashMap<>());
            finished.put(product.instrument().id(), known);
        }
        for (Map.Entry<LocalDate, double[]> entry : course(parts).entrySet()) {
            LocalDate day = entry.getKey();
            if (day.isBefore(first)) continue;
            Instant open = session.at(day, session.open());
            Instant close = session.at(day, session.close());
            if (open.isAfter(now) || end != null && open.isAfter(end.at())) break;
            boolean lastDay = end != null && !end.at().isAfter(close);
            if (request.period() == AggregationPeriod.ONE_DAY) {
                DemoTape.Quiet quiet = listed(open, close);
                if (close.isAfter(now)) {
                    candles.add(candle(product, day, open, soFar(parts, open, now), lastDay && !end.at().isAfter(now) ? end : null, DemoTape.pieces(exchange, quiet, open, now)));
                } else {
                    candles.add(known.candles().computeIfAbsent(day, ignored -> candle(product, day, open, entry.getValue(), lastDay ? end : null,
                            DemoTape.pieces(exchange, quiet, open, close))));
                }
                continue;
            }
            if (day.isBefore(today.minusDays(14))) continue;
            DemoTape.Quiet quiet = listed(open, close);
            for (Instant start = open; start.isBefore(close) && !start.isAfter(now); start = start.plus(step)) {
                // A product that opens beyond its barrier still has the candle in which it ended.
                if (end != null && !start.isBefore(end.at()) && !(start.equals(open) && start.equals(end.at()))) break;
                Instant until = start.plus(step).isAfter(now) ? now : start.plus(step);
                double from = level(parts, start);
                double to = level(parts, until.isAfter(close) ? close : until);
                candles.add(candle(product, day, start, new double[] {from, Math.max(from, to), Math.min(from, to), to},
                        lastDay && !end.at().isAfter(until) ? end : null, DemoTape.pieces(exchange, quiet, start, until)));
            }
        }
        return candles;
    }

    /** Open, high, low and last of a running day, from what has happened up to now. */
    private double[] soFar(Map<String, Double> parts, Instant open, Instant now) {
        double[] ohlc = new double[4];
        java.util.Arrays.fill(ohlc, level(parts, open));
        ohlc[3] = level(parts, now);
        Duration step = Duration.between(open, now).dividedBy(40);
        for (int i = 1; i <= 40; i++) {
            double price = i == 40 ? ohlc[3] : level(parts, open.plus(step.multipliedBy(i)));
            ohlc[1] = Math.max(ohlc[1], price);
            ohlc[2] = Math.min(ohlc[2], price);
        }
        return ohlc;
    }

    /** @param end the end of the product when it falls into this candle, which then closes at the last price */
    private static Candle candle(DemoProducts.Product product, LocalDate day, Instant start, double[] underlying, DemoProducts.End end, long volume) {
        double[] prices = product.prices(underlying, day);
        BigDecimal open = onGrid(prices[0]);
        BigDecimal close = onGrid(end == null ? prices[3] : end.price());
        BigDecimal one = onGrid(prices[1]);
        BigDecimal other = onGrid(prices[2]);
        return new Candle(start, open, one.max(other).max(open).max(close), one.min(other).min(open).min(close), close, volume);
    }

    // ── Trades ──────────────────────────────────────────────────

    /**
     * The single trades of a listing from one moment to another, oldest first; they add up to the pieces its candles show.
     * A bank publishes none, and neither do an exchange rate and an outage.
     */
    public List<TradeTick> trades(Listing listing, Instant from, Instant until) {
        check();
        List<TradeTick> trades = new ArrayList<>();
        ZoneId zone = courses.containsKey(listing.instrumentId()) && !beside(listing.exchangeId()) ? courses.get(listing.instrumentId()).zone() : session(listing.exchangeId()).zone();
        for (LocalDate day = from.atZone(zone).toLocalDate(); !day.isAfter(until.atZone(zone).toLocalDate()); day = day.plusDays(1)) {
            for (TradeTick trade : tape.trades(listing, day, until)) if (!trade.time().isBefore(from)) trades.add(trade);
        }
        return trades;
    }

    /** The quote of a listing at a moment. */
    MarketDataSnapshot at(Listing listing, Instant moment) {
        return generated(listing, moment);
    }

    /** The session of a home exchange on a day; null where hardly anybody trades and on a day without trading. */
    DemoTape.Busy busy(Listing listing, LocalDate day) {
        String exchange = listing.exchangeId();
        if (beside(exchange) || List.of(DELAYED_VENUE, QUIET_VENUE, FX_VENUE).contains(exchange) || quotedByIssuer(listing.instrumentId())) return null;
        Course course = courses.get(listing.instrumentId());
        if (course != null) return DemoSession.busy(course, shapes.get(listing.instrumentId()), day, clock.instant());
        if (!weekday(day).equals(day)) return null;
        Session session = session(exchange);
        return new DemoTape.Busy(session.at(day, session.open()), session.at(day, session.close()), dayPieces(listing.instrumentId(), day),
                new DemoRhythm(listing.instrumentId().hashCode() * 31L + day.toEpochDay()));
    }

    /** The pieces of a share that change hands at its home exchange on a whole day. */
    private long dayPieces(String instrumentId, LocalDate day) {
        DayShape shape = shapes.get(instrumentId);
        return shape == null ? 100_000L : shape.volume(day, clock.instant().atZone(ZONE).toLocalDate());
    }

    /** The session of a venue away from the home exchange, where a trade is rare; null for every other one and on a day without trading. */
    DemoTape.Quiet quiet(Listing listing, LocalDate day) {
        String exchange = listing.exchangeId();
        if (!weekday(day).equals(day) || DIRECT_VENUE.equals(exchange) || FX_VENUE.equals(exchange)) return null;
        if (quotedByIssuer(listing.instrumentId())) {
            Session session = product(listing.instrumentId()).map(product -> hours(product.parts())).orElse(BERLIN_DAY);
            return listed(session.at(day, session.open()), session.at(day, session.close()));
        }
        double chance = switch (exchange) {
            case EVENING_VENUE -> 0.3;
            case QUIET_VENUE -> 0.2;
            case DELAYED_VENUE -> 0.06;
            default -> 0;
        };
        if (chance == 0) return null;
        Session session = beside(exchange) ? LONG_DAY : session(exchange);
        // Away from home nobody trades more than some thousand euros at once, however many pieces the home exchange sees.
        double price = Double.parseDouble(base(listing.instrumentId())[0]) * euroPer(listing.instrumentId());
        double usual = Math.max(1, Math.min(courses.containsKey(listing.instrumentId()) ? Double.MAX_VALUE : dayPieces(listing.instrumentId(), day) / 4000.0, 3000 / price));
        return new DemoTape.Quiet(session.at(day, session.open()), session.at(day, session.close()), chance, usual);
    }

    /** An exchange that also lists a product: a handful of trades a day, in round numbers. */
    private static DemoTape.Quiet listed(Instant open, Instant close) {
        return new DemoTape.Quiet(open, close, 0.012, 0);
    }

    /** The pieces of a venue on a day, or up to a moment of it. */
    private long wholeDay(Listing listing, LocalDate day, Instant until) {
        DemoTape.Busy busy = busy(listing, day);
        if (busy != null) return until == null ? busy.pieces() : busy.between(busy.opens(), until);
        DemoTape.Quiet quiet = quiet(listing, day);
        if (quiet == null) return 100_000L;
        if (until != null || quiet.usual() <= 0) return DemoTape.pieces(listing, quiet, quiet.opens(), until == null ? quiet.closes() : until);
        double minutes = Duration.between(quiet.opens(), quiet.closes()).toMinutes();
        // What its trades add up to on average, without counting every one of years.
        return Math.round(quiet.chance() * minutes * quiet.usual() * 2.1 * (0.75 + 0.5 * DemoRhythm.unit(listing.id().value().hashCode(), day.toEpochDay())));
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
        Optional<DemoProducts.Product> product = product(listing.instrumentId());
        if (product.isPresent()) {
            List<Candle> candles = followed(product.get(), request);
            return !listing.exchangeId().equals(DIRECT_VENUE) ? candles : candles.stream()
                    .map(candle -> new Candle(candle.time(), candle.open(), candle.high(), candle.low(), candle.close(), 0L)).toList();
        }
        Instant now = clock.instant();
        if (beside(listing.exchangeId())) return besideCandles(listing, request, now);
        Course course = courses.get(listing.instrumentId());
        if (course != null) return DemoSession.candles(course, shapes.get(listing.instrumentId()), request, now);
        Session session = session(listing.exchangeId());
        LocalDate today = now.atZone(ZONE).toLocalDate();
        LocalDate first = request.startDate().isBefore(ANCHOR) ? ANCHOR : request.startDate();
        Map<LocalDate, BigDecimal[]> days = days(listing.instrumentId(), today);
        List<Candle> candles = new ArrayList<>();
        if (request.period() == AggregationPeriod.ONE_DAY && request.startDate().isBefore(ANCHOR)) {
            candles.addAll(earlier(listing.instrumentId(), session, request.startDate(), lastSession(now)));
        }
        Duration step = BarSeries.nominal(request.period());
        for (Map.Entry<LocalDate, BigDecimal[]> day : days.entrySet()) {
            if (day.getKey().isBefore(first)) continue;
            BigDecimal[] ohlc = day.getValue();
            Instant open = session.at(day.getKey(), session.open());
            Instant close = session.at(day.getKey(), session.close());
            boolean daily = request.period() == AggregationPeriod.ONE_DAY;
            if ((daily ? open : session.at(day.getKey(), session.early())).isAfter(now)) break;
            if (daily) {
                // The running day shows what has happened so far.
                BigDecimal last = now.isBefore(close) ? intraday(listing.instrumentId(), ohlc, open, close, now) : ohlc[3];
                candles.add(new Candle(open, ohlc[0], ohlc[1].max(last), ohlc[2].min(last), last, wholeDay(listing, day.getKey(), now.isBefore(close) ? now : null)));
                continue;
            }
            // Keep intraday history small: the last ten trading days are enough for every demo.
            if (day.getKey().isBefore(today.minusDays(14))) continue;
            Instant late = session.at(day.getKey(), session.late());
            DemoTape.Busy busy = busy(listing, day.getKey());
            DemoTape.Quiet quiet = busy == null ? quiet(listing, day.getKey()) : null;
            for (Instant start = session.at(day.getKey(), session.early()); start.isBefore(late) && !start.isAfter(now); start = start.plus(step)) {
                if (request.start() != null && start.isBefore(request.start())) continue;
                Instant end = start.plus(step).isAfter(now) ? now : start.plus(step);
                if (start.isBefore(open) || !start.isBefore(close)) {
                    // Outside the session: around the opening price before it, around the closing price after it.
                    BigDecimal anchor = start.isBefore(open) ? ohlc[0] : ohlc[3];
                    BigDecimal from = outside(listing.instrumentId(), anchor, start);
                    BigDecimal to = outside(listing.instrumentId(), anchor, end);
                    candles.add(new Candle(start, from, from.max(to), from.min(to), to, 40L));
                    continue;
                }
                BigDecimal from = intraday(listing.instrumentId(), ohlc, open, close, start);
                BigDecimal to = intraday(listing.instrumentId(), ohlc, open, close, end.isAfter(close) ? close : end);
                candles.add(new Candle(start, from, from.max(to), from.min(to), to,
                        busy != null ? busy.between(start, end) : quiet != null ? DemoTape.pieces(listing, quiet, start, end) : 1_000L));
            }
        }
        return candles;
    }

    /**
     * The years before the anchor, oldest first: a walk backwards from the anchor's opening price, so that no price from
     * the anchor on changes and a longer request only adds days in front. It rises over the years, in waves, with gaps
     * between the days. Products did not exist then and the exchange rate stands still, so neither has any.
     */
    private List<Candle> earlier(String instrumentId, Session session, LocalDate from, LocalDate today) {
        String[] base = base(instrumentId);
        if (instrumentId.equals("DEMO-EURUSD") || base[1].equals("0.01") && new BigDecimal(base[0]).compareTo(BigDecimal.TEN) < 0) return List.of();
        DayShape shape = shapes.get(instrumentId);
        double next = Double.parseDouble(base[0]) * (shape == null ? 1 : shape.factor(ANCHOR, today));
        Random random = new Random(instrumentId.hashCode() * 31L + 7);
        double phase = random.nextDouble() * Math.PI * 2;
        java.util.LinkedList<Candle> candles = new java.util.LinkedList<>();
        int count = 0;
        for (LocalDate day = ANCHOR.minusDays(1); !day.isBefore(from) && !day.isBefore(EARLIEST); day = day.minusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            double close = next / (1 + random.nextGaussian() * 0.003);
            double open = close / (1 + 0.0004 + 0.0024 * Math.sin(count++ / 34.0 + phase) + random.nextGaussian() * 0.011);
            double high = Math.max(open, close) * (1.001 + Math.abs(random.nextGaussian()) * 0.004);
            double low = Math.min(open, close) * (0.999 - Math.abs(random.nextGaussian()) * 0.004);
            candles.addFirst(new Candle(session.at(day, session.open()), scaled(open, 2), scaled(high, 2), scaled(low, 2), scaled(close, 2),
                    60_000L + random.nextInt(90_000)));
            next = open;
        }
        return candles;
    }

    /** Open, high, low, close per trading day from the anchor up to {@code until}: a seeded walk per instrument. */
    private Map<LocalDate, BigDecimal[]> days(String instrumentId, LocalDate until) {
        LocalDate session = lastSession(clock.instant());
        Walk known = walks.get(instrumentId);
        if (known != null && known.until().equals(until) && known.session().equals(session)) return known.days();
        Map<LocalDate, BigDecimal[]> days = walk(instrumentId, until, session);
        walks.put(instrumentId, new Walk(until, session, days));
        return days;
    }

    /** The last day on which the German exchanges have opened. In the early morning that is still the day before. */
    public static LocalDate lastSession(Instant now) {
        LocalDate day = weekday(now.atZone(ZONE).toLocalDate());
        return BERLIN_DAY.at(day, BERLIN_DAY.early()).isAfter(now) ? weekday(day.minusDays(1)) : day;
    }

    /** @param session what a {@link DayShape} calls today */
    private Map<LocalDate, BigDecimal[]> walk(String instrumentId, LocalDate until, LocalDate session) {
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
            double factor = shape == null ? 1 : shape.factor(day, session);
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

    /** A slow swing of a few tenths of a percent, for the hours in which hardly anybody trades. */
    private static BigDecimal outside(String instrumentId, BigDecimal anchor, Instant at) {
        double minutes = at.getEpochSecond() / 60.0 + Math.floorMod(instrumentId.hashCode(), 90);
        double swing = 0.0012 * Math.sin(minutes / 17) + 0.0008 * Math.sin(minutes / 7);
        return anchor.multiply(BigDecimal.valueOf(1 + swing)).setScale(anchor.scale(), RoundingMode.HALF_EVEN);
    }

    private BigDecimal priceAt(String instrumentId, Session session, Instant at) {
        LocalDate latestDay = weekday(at.atZone(session.zone()).toLocalDate());
        // Before a session beyond the first one of all days the price is still that of the day before.
        if (!session.equals(BERLIN_DAY) && latestDay.isAfter(ANCHOR) && session.at(latestDay, session.early()).isAfter(at)) {
            latestDay = weekday(latestDay.minusDays(1));
        }
        // Asked for a moment of an earlier day, the walk up to today knows it too.
        LocalDate until = clock.instant().atZone(ZONE).toLocalDate();
        BigDecimal[] latest = days(instrumentId, latestDay.isAfter(until) ? latestDay : until).get(latestDay);
        if (latest == null) return new BigDecimal(base(instrumentId)[0]);
        return intraday(instrumentId, latest, session.at(latestDay, session.open()), session.at(latestDay, session.close()), at);
    }

    /** The time of the last trade: now while somebody trades, else the end of the last trading day. */
    private static Instant lastTrade(Session session, Instant now) {
        LocalDate day = now.atZone(session.zone()).toLocalDate();
        while (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY
                || session.at(day, session.early()).isAfter(now)) day = day.minusDays(1);
        Instant end = session.at(day, session.late()).minusSeconds(1);
        return now.isAfter(end) ? end : now;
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
