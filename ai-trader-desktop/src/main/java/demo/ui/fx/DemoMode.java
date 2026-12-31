package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.adapter.demo.app.DemoUsCompanies;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.workspace.FxPerspectives;

import java.math.BigDecimal;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * The application-wide demo mode: the whole program runs on invented data, without a login, a
 * broker session or any network access. It is switched on with the program argument
 * {@code --demo} or with {@code -Daitrader.demo=true}.
 *
 * <p>What it changes, all in one place:
 * <ul>
 *   <li>every broker and information source is the {@link DemoBroker};</li>
 *   <li>the partial switches of single features ({@code aitrader.trading}, {@code aitrader.livetrading},
 *       {@code aitrader.events}) are set to {@code demo};</li>
 *   <li>the data directory is {@code ~/.ai-trader/demo} unless {@code aitrader.home} names another,
 *       so layouts, watchlists and plans of the demo never mix with the real ones;</li>
 *   <li>{@code -Daitrader.demo.time=2026-03-16T10:30:00Z} freezes the clock, which makes every
 *       number repeatable for automated interface tests;</li>
 *   <li>{@code -Daitrader.demo.login=later} leaves the login to the user: the windows then show what they show in the
 *       real program between the start and the login, and "Anmelden" lets the invented data in.</li>
 * </ul>
 * No order function exists in this mode; binding orders stay locked as everywhere else.
 */
public final class DemoMode {
    public static final String PROPERTY = "aitrader.demo";
    public static final String TIME_PROPERTY = "aitrader.demo.time";
    /** With the value {@code later} the demo waits until somebody logs in, as the real program does after its start. */
    public static final String LOGIN_PROPERTY = "aitrader.demo.login";
    public static final String ARGUMENT = "--demo";
    public static final String WATCHLIST = "Demo-Werte";
    /** A second watchlist with invented American shares, for the hours after Xetra has closed. */
    public static final String US_WATCHLIST = "Demo-US-Werte";

    private DemoMode() {
    }

    /** Whether the demo mode is asked for by argument or system property. */
    public static boolean requested(List<String> arguments) {
        String property = System.getProperty(PROPERTY, "");
        return (arguments != null && arguments.contains(ARGUMENT)) || property.equalsIgnoreCase("true") || property.equalsIgnoreCase("demo");
    }

    public static boolean active() {
        return requested(null);
    }

    /** Switch the demo mode on for this run; must happen before anything reads the data directory. */
    public static void activate() {
        System.setProperty(PROPERTY, "true");
        for (String feature : List.of("aitrader.trading", "aitrader.livetrading", "aitrader.events")) System.setProperty(feature, "demo");
        String home = System.getProperty("aitrader.home");
        if (home == null || home.isBlank()) {
            System.setProperty("aitrader.home", Paths.get(System.getProperty("user.home"), ".ai-trader", "demo").toString());
        }
    }

    /** The clock of the demo: the system clock, or a fixed instant from {@link #TIME_PROPERTY}. */
    public static Clock clock() {
        String fixed = System.getProperty(TIME_PROPERTY, "").strip();
        if (fixed.isEmpty()) return Clock.systemUTC();
        try {
            return Clock.fixed(Instant.parse(fixed), ZoneId.of("UTC"));
        } catch (DateTimeParseException invalid) {
            throw new IllegalArgumentException("-D" + TIME_PROPERTY + " erwartet einen Zeitpunkt wie 2026-03-16T10:30:00Z, nicht „" + fixed + "“.");
        }
    }

    /** Whether the demo connects by itself. */
    static boolean connects() {
        return !System.getProperty(LOGIN_PROPERTY, "").strip().equalsIgnoreCase("later");
    }

    public static boolean clockRuns() {
        return System.getProperty(TIME_PROPERTY, "").isBlank();
    }

    /** The demo's prices move day and night, so its practice orders are executed day and night. */
    static com.aresstack.aitrader.domain.trading.data.TradingCalendar tradingHours() {
        return new com.aresstack.aitrader.domain.trading.data.TradingCalendar() {
            @Override public ZoneId zone() { return ZoneId.of("Europe/Berlin"); }
            @Override public boolean tradingDay(java.time.LocalDate day) { return true; }
            @Override public java.time.LocalTime sessionOpen(java.time.LocalDate day) { return java.time.LocalTime.MIN; }
            @Override public java.time.LocalTime sessionClose(java.time.LocalDate day) { return java.time.LocalTime.MAX; }
            @Override public boolean holidaysKnown() { return true; }
        };
    }

    /**
     * The weights of the demo indexes: exact, because their level is defined as the sum of the members'
     * prices times their index factors. The demo therefore shows the contribution view with point
     * contributions that add up to the index without a difference.
     */
    public static com.aresstack.aitrader.analysis.contribution.IndexWeightPort indexWeights() {
        return (indexIsin, members) -> {
            DemoIndexes.Basket basket = DemoIndexes.basket(indexIsin).orElse(null);
            if (basket == null || members.isEmpty()) return java.util.Optional.empty();
            int columns = members.get(0).closes().length;
            for (int column = columns - 1; column >= 0; column--) {
                java.util.Map<String, Double> parts = new java.util.LinkedHashMap<>();
                double level = 0;
                for (var member : members) {
                    var factor = basket.pointsPerPrice(member.id());
                    double close = member.closes()[column];
                    if (factor.isEmpty() || Double.isNaN(close)) break;
                    parts.put(member.id(), factor.get().doubleValue() * close);
                    level += factor.get().doubleValue() * close;
                }
                if (parts.size() != members.size() || level == 0) continue;
                double total = level;
                parts.replaceAll((id, part) -> part / total);
                return java.util.Optional.of(new com.aresstack.aitrader.analysis.contribution.IndexWeights(parts, column,
                        com.aresstack.aitrader.analysis.contribution.IndexWeights.Quality.PUBLISHED,
                        "Demo-Daten (Stückzahl × Kurs, erfunden)", null));
            }
            return java.util.Optional.empty();
        };
    }

    /**
     * Collect the demo indexes, so the market overview, the screener and the sector views start filled. A data
     * directory of an earlier version that knows fewer indexes or members is brought up to date.
     */
    static void fillIndexes(IndexDirectory indices) {
        List<MarketIndex> wanted = new DemoIndexes(clock()).collectCatalog(null).indexes();
        boolean complete = wanted.stream().allMatch(index -> indices.catalog().byIsin(index.isin()).isPresent()
                && indices.composition(index.isin()).filter(known -> known.members().size() == index.constituentCount()).isPresent());
        if (complete) return;
        List<String> isins = indices.refreshCatalog().indexes().stream().map(MarketIndex::isin).toList();
        indices.refreshCompositions(isins);
    }

    /**
     * The first watchlists, when the demo starts without any entry: the demo companies and products, and some American
     * shares grouped by their sector. They look as if somebody had collected them over the last weeks.
     */
    static void fillWatchlist(Watchlists watchlists, DemoBroker broker) {
        if (watchlists.all().stream().anyMatch(list -> !list.entries().isEmpty())) return;
        List<WatchlistEntry> own = new ArrayList<>();
        List<WatchlistEntry> american = new ArrayList<>();
        // The market answers only after the login; the prices of the past are needed before.
        broker.supply().reconnect();
        try {
            for (DemoCompanies.Company company : DemoCompanies.all()) own.add(entry(broker, company.instrument(), "", own.size()));
            for (Instrument product : List.of(DemoMarket.PRODUCT, DemoMarket.SECOND_PRODUCT, DemoMarket.TURBO)) own.add(entry(broker, product, "", own.size()));
            for (DemoUsCompanies.Share share : DemoUsCompanies.shares()) {
                Instrument instrument = share.company().instrument();
                if (US_FAVOURITES.contains(instrument.symbol())) american.add(entry(broker, instrument, share.company().sector(), american.size() + 3));
            }
        } finally {
            broker.supply().disconnect();
        }
        fill(watchlists, watchlists.target(null).id(), WATCHLIST, own);
        fill(watchlists, watchlists.create(US_WATCHLIST).id(), US_WATCHLIST, american);
    }

    private static final List<String> US_FAVOURITES = List.of("ARVX", "LMOD", "PXMR", "EVTH", "SCTA", "STLK", "MLWK", "GNRL", "HVPT", "TRHV");

    /** Watched for one to eleven weeks, since a day on which it was traded. */
    private static WatchlistEntry entry(DemoBroker broker, Instrument instrument, String group, int number) {
        Listing listing = DemoMarket.listing(instrument, instrument.exchangeIds().getFirst());
        WatchlistEntry entry = new WatchlistEntry(instrument.name(), listing, group, instrument.isin(), instrument.wkn());
        LocalDate from = clock().instant().atZone(ZoneId.of("Europe/Berlin")).toLocalDate().minusDays(7 + number * 17 % 71);
        return broker.supply().market().load(listing, new HistoryRequest(from, AggregationPeriod.ONE_DAY)).candles().stream().findFirst()
                .map(day -> entry.startingAt(day.time().atZone(ZoneId.of("Europe/Berlin")).toLocalDate(), day.close())).orElse(entry);
    }

    private static void fill(Watchlists watchlists, String id, String name, List<WatchlistEntry> entries) {
        watchlists.update(id, list -> new com.aresstack.aitrader.domain.Watchlist(list.id(), name, entries));
    }

    /**
     * What belongs to a private investor's depot beside the products and shares the demo broker holds from the start: a call on
     * an American share, a stop close to the price and an order that waits for a lower one.
     */
    static void fillDepot(DemoBroker broker) {
        // Prices and the order desk answer only while the demo is connected.
        broker.connect();
        try {
            broker.derivatives().example("DEMO-LMOD", ProductType.CLASSIC_CALL).ifPresent(call -> broker.supply().account()
                    .position(TradingFixtures.ACCOUNT, call.id(), "600", DemoMarket.onGrid(price(broker, listing(call)) * 1.08).toPlainString()));
            Listing held = listing(DemoCompanies.byInstrumentId("DEMO-C").orElseThrow().instrument());
            wait(broker, "stopp", OrderDraft.builder(held, OrderDraft.Side.SELL, OrderDraft.Type.STOP, BigDecimal.valueOf(25))
                    .stop(DemoMarket.onGrid(price(broker, held) * 0.97)));
            Listing wanted = listing(DemoCompanies.byInstrumentId("DEMO-B").orElseThrow().instrument());
            wait(broker, "kauf", OrderDraft.builder(wanted, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, BigDecimal.valueOf(25))
                    .limit(DemoMarket.onGrid(price(broker, wanted) * 0.95)));
        } finally {
            broker.close();
        }
    }

    private static Listing listing(Instrument instrument) {
        return DemoMarket.listing(instrument, instrument.exchangeIds().getFirst());
    }

    private static double price(DemoBroker broker, Listing listing) {
        return broker.marketDataPort().load(listing).last().orElseThrow().price().doubleValue();
    }

    private static void wait(DemoBroker broker, String request, OrderDraft.Builder order) {
        broker.orderTradingPort().place(TradingFixtures.ACCOUNT, "demo-" + request, order.validity(OrderDraft.Validity.GOOD_TILL_CANCELLED).build());
    }
}
