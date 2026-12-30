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
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import demo.ui.fx.workspace.FxPerspectives;

import java.math.BigDecimal;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Instant;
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
 *       number repeatable for automated interface tests.</li>
 * </ul>
 * No order function exists in this mode; binding orders stay locked as everywhere else.
 */
public final class DemoMode {
    public static final String PROPERTY = "aitrader.demo";
    public static final String TIME_PROPERTY = "aitrader.demo.time";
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

    public static boolean clockRuns() {
        return System.getProperty(TIME_PROPERTY, "").isBlank();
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

    /** A first watchlist with the demo companies and products, when the demo starts without any entry. */
    static void fillWatchlist(Watchlists watchlists, DemoBroker broker) {
        if (watchlists.all().stream().anyMatch(list -> !list.entries().isEmpty())) return;
        List<Instrument> instruments = new ArrayList<>();
        for (DemoCompanies.Company company : DemoCompanies.all()) instruments.add(company.instrument());
        instruments.addAll(List.of(DemoMarket.PRODUCT, DemoMarket.SECOND_PRODUCT, DemoMarket.TURBO));
        fill(watchlists, watchlists.target(null).id(), WATCHLIST, instruments);
        List<Instrument> american = DemoUsCompanies.shares().stream().map(share -> share.company().instrument())
                .filter(instrument -> US_FAVOURITES.contains(instrument.symbol())).toList();
        fill(watchlists, watchlists.create(US_WATCHLIST).id(), US_WATCHLIST, american);
    }

    private static final List<String> US_FAVOURITES = List.of("ARVX", "LMOD", "PXMR", "EVTH", "SCTA", "STLK", "MLWK", "GNRL", "HVPT", "TRHV");

    private static void fill(Watchlists watchlists, String id, String name, List<Instrument> instruments) {
        for (Instrument instrument : instruments) {
            Listing listing = DemoMarket.listing(instrument, instrument.exchangeIds().getFirst());
            watchlists.add(id, new WatchlistEntry(instrument.name(), listing, "", instrument.isin(), instrument.wkn()));
        }
        watchlists.update(id, list -> new com.aresstack.aitrader.domain.Watchlist(list.id(), name, list.entries()));
    }

    /**
     * A depot as a private investor might have it, beside the position every demo starts with: a share, a call on an
     * American share and a knock-out, bought a little below or above today's price, a stop close to the price and an
     * order that waits for a lower one.
     */
    static void fillDepot(DemoBroker broker) {
        AccountId depot = TradingFixtures.ACCOUNT;
        // The invented market answers only while it is connected.
        broker.connect();
        try {
            Instrument share = DemoCompanies.byInstrumentId("DEMO-C").orElseThrow().instrument();
            hold(broker, depot, share, 40, 0.94);
            hold(broker, depot, DemoMarket.TURBO, 500, 0.91);
            broker.derivatives().example("DEMO-LMOD", ProductType.CLASSIC_CALL).ifPresent(call -> hold(broker, depot, call, 600, 1.08));
            order(broker, depot, "DEMO-O1", share, OrderDraft.Side.SELL, 40, null, price(broker, share) * 0.97);
            Instrument wanted = DemoCompanies.byInstrumentId("DEMO-B").orElseThrow().instrument();
            order(broker, depot, "DEMO-O2", wanted, OrderDraft.Side.BUY, 25, price(broker, wanted) * 0.95, null);
            broker.valueDepotAtMarket();
        } finally {
            broker.close();
        }
    }

    private static double price(DemoBroker broker, Instrument instrument) {
        return broker.marketDataPort().load(DemoMarket.listing(instrument, instrument.exchangeIds().getFirst())).last().orElseThrow().price().doubleValue();
    }

    /** @param paid a part of today's price */
    private static void hold(DemoBroker broker, AccountId depot, Instrument instrument, int pieces, double paid) {
        broker.supply().account().position(depot, instrument.id(), Integer.toString(pieces), DemoMarket.onGrid(price(broker, instrument) * paid).toPlainString());
    }

    private static void order(DemoBroker broker, AccountId depot, String id, Instrument instrument, OrderDraft.Side side, int pieces, Double limit, Double stop) {
        Instant now = broker.environment().clock().instant();
        broker.supply().account().store(depot, new BrokerOrder(id, instrument.id(), instrument.exchangeIds().getFirst(), side, stop == null ? "Limit" : "Stop Market",
                BigDecimal.valueOf(pieces), limit == null ? null : DemoMarket.onGrid(limit), stop == null ? null : DemoMarket.onGrid(stop), "bis auf Widerruf",
                OrderLifecycleStatus.ACTIVE, OrderActionState.NONE, BigDecimal.ZERO, List.of(), now, now));
    }
}
