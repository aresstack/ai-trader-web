package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.demo.app.DemoBroker;
import com.aresstack.aitrader.adapter.demo.app.DemoIndexes;
import com.aresstack.aitrader.adapter.demo.app.DemoStockFigures;
import com.aresstack.aitrader.adapter.local.alerts.JsonAlertStore;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertKinds;
import com.aresstack.aitrader.application.alerts.AlertMarket;
import com.aresstack.aitrader.application.alerts.AlertStore;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.IndexDataStore;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.alerts.conditions.ScreenerCondition;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.research.alerts.AlertSearches;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * The invented markets of the demo mode with everything the windows about whole markets need, but without the application
 * around it: the same broker, the same collection of daily bars, the same shared state.
 */
public final class DemoMarkets implements AutoCloseable {
    /** An evening after New York's close: every day is complete. */
    public static final String EVENING = "2026-12-29T22:00:00Z";
    public static final String US = "demo-us", GERMAN = "demo";

    /** A clock the test can move. */
    static final class MovableClock extends Clock {
        volatile Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        @Override public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override public Clock withZone(ZoneId zone) {
            MovableClock own = this;
            return new Clock() {
                @Override public ZoneId getZone() {
                    return zone;
                }

                @Override public Clock withZone(ZoneId other) {
                    return own.withZone(other);
                }

                @Override public Instant instant() {
                    return own.now;
                }
            };
        }

        @Override public Instant instant() {
            return now;
        }
    }

    public final MovableClock clock;
    public final DemoBroker broker;
    public final MarketOverview overview;
    public final Watchlists watchlists;
    public final IndexDirectory indices;
    public final ResearchServices services = new ResearchServices();
    public final Notifications notifications = new Notifications();
    public final AtomicBoolean online = new AtomicBoolean(true);
    public final ExecutorService worker = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "demo-markets");
        thread.setDaemon(true);
        return thread;
    });
    public final DesktopContext context;
    public final StockServices stocks;
    private final List<FxWorkspace> workspaces = new ArrayList<>();
    /** The program's alarms with the one kind the searches use. */
    public final AlertDesk alerts;
    private final boolean kept;
    /** Whoever read daily prices before this program began, for another one. */
    private final Set<Thread> others = readers();

    /**
     * @param folder     where searches and figures are kept; null keeps nothing
     * @param connection null without a toolkit
     */
    public DemoMarkets(String instant, Path folder, ConnectionController connection) {
        this(instant, folder, connection, true);
    }

    /** @param connected false for a program that has not been signed in yet: nothing can be read */
    public DemoMarkets(String instant, Path folder, ConnectionController connection, boolean connected) {
        online.set(connected);
        kept = folder != null;
        clock = new MovableClock(Instant.parse(instant));
        broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, clock));
        broker.connect();
        overview = new MarketOverview(broker.instrumentSearchPort(), broker.listingPort(), broker.historicalDataPort(), broker.marketDataPort(), List::of);
        watchlists = new Watchlists(new WatchlistStore() {
            @Override public List<Watchlist> load() {
                return List.of();
            }

            @Override public void save(List<Watchlist> lists) {
            }
        });
        DemoIndexes indexes = new DemoIndexes(clock);
        indices = new IndexDirectory(indexes, indexes, new Memory());
        indices.refreshCatalog();
        DemoIndexes.baskets().forEach(basket -> indices.refreshComposition(basket.instrument().isin()));
        services.provide(Notifications.class, notifications);
        context = new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""), watchlists, null, connection,
                ListingPreference.first(), worker, indices, null, null, null, null, null, null, (SecurityInformation) null, null, null, services);
        CachedDailyHistory history = new CachedDailyHistory(new BrokerDailySource(context, 0),
                folder == null ? new Days() : new DailyHistoryFiles(folder.resolve("history")), online::get, clock);
        stocks = StockServices.create(services, context, history, online::get, folder, clock, new DemoStockFigures(LocalDate.now(clock)), true);
        AlertKinds kinds = new AlertKinds().register(new ScreenerCondition.Kind(() -> services.find(AlertSearches.class).map(AlertSearches::choices).orElse(List.of())));
        alerts = new AlertDesk(kinds, folder == null ? AlertStore.none() : new JsonAlertStore(folder.resolve("alerts.json")),
                AlertMarket.of(overview, ListingPreference.first()), clock, worker);
        services.provide(AlertDesk.class, alerts);
        alerts.start();
    }

    public static DemoMarkets open(String instant) {
        return new DemoMarkets(instant, null, null);
    }

    public SearchDesk searches() {
        return stocks.searches();
    }

    public StockDesk desk() {
        return stocks.searches().stocks();
    }

    /** The state of a market once every share of it is there. */
    public MarketFacts full(String market) throws InterruptedException {
        for (long until = System.nanoTime() + Duration.ofSeconds(60).toNanos(); System.nanoTime() < until; Thread.sleep(20)) {
            Optional<MarketFacts> facts = desk().await(market, Duration.ofSeconds(20)).filter(known -> known.members() > 0 && known.stocks().size() == known.members());
            if (facts.isPresent()) return facts.get();
        }
        throw new AssertionError("Not every share of " + market + " has arrived");
    }

    public Instrument instrument(String nameOrIsin) {
        return overview.findInstruments(nameOrIsin).instruments().getFirst();
    }

    /** A desk of windows around the markets, kept in this file; create it on the FX thread. */
    public FxWorkspace workspace(Path file) {
        Perspectives perspectives = new Perspectives(new JsonWorkspaceStore(file));
        perspectives.load();
        FxWorkspace workspace = new FxWorkspace(perspectives.active(),
                new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), watchlists, null, worker));
        workspaces.add(workspace);
        return workspace;
    }

    /** What the linked windows of that desk show; empty while nobody has picked anything. */
    public static String picked(FxWorkspace workspace) {
        return workspace.focusSelection().map(selection -> selection.instrument().isin()).orElse("");
    }

    /** Puts these into a list of the user's; returns the id the list has as a market. */
    public String watch(String list, List<Instrument> instruments) {
        String id = watchlists.all().stream().filter(known -> known.name().equals(list)).findFirst().orElseGet(() -> watchlists.create(list)).id();
        for (Instrument instrument : instruments) {
            Listing listing = overview.listings(instrument).getFirst();
            watchlists.add(id, new WatchlistEntry(instrument.name(), listing, "", instrument.isin(), instrument.wkn()));
        }
        return StockMarkets.LIST + id;
    }

    @Override public void close() {
        workspaces.forEach(FxWorkspace::close);
        services.close();
        broker.shutdown();
        worker.shutdownNow();
        if (kept) awaitWriters();
    }

    /** Whoever is just writing a file finishes it before the test deletes the folder. */
    private void awaitWriters() {
        try {
            worker.awaitTermination(3, TimeUnit.SECONDS);
            for (Thread reader : readers()) if (!others.contains(reader)) reader.join(3000);
        } catch (InterruptedException ending) {
            Thread.currentThread().interrupt();
        }
    }

    private static Set<Thread> readers() {
        return Thread.getAllStackTraces().keySet().stream().filter(thread -> thread.getName().startsWith("daily-history-")).collect(Collectors.toSet());
    }

    /** Daily bars in memory. */
    private static final class Days implements CachedDailyHistory.Store {
        private final Map<String, DailySeries> series = new ConcurrentHashMap<>();

        @Override public Optional<DailySeries> load(String marketId, String isin) {
            return Optional.ofNullable(series.get(marketId + "|" + isin));
        }

        @Override public void save(String marketId, DailySeries one) {
            series.put(marketId + "|" + one.isin(), one);
        }
    }

    private static final class Memory implements IndexDataStore {
        private volatile IndexCatalog catalog;
        private final Map<String, List<IndexComposition>> compositions = new ConcurrentHashMap<>();

        @Override public Optional<IndexCatalog> loadCatalog() {
            return Optional.ofNullable(catalog);
        }

        @Override public void saveCatalog(IndexCatalog value) {
            catalog = value;
        }

        @Override public Optional<IndexComposition> latestComposition(String isin) {
            return compositionHistory(isin).stream().findFirst();
        }

        @Override public List<IndexComposition> compositionHistory(String isin) {
            return List.copyOf(compositions.getOrDefault(isin, List.of()));
        }

        @Override public void appendComposition(IndexComposition composition) {
            compositions.computeIfAbsent(composition.indexIsin(), isin -> new ArrayList<>()).addFirst(composition);
        }
    }
}
