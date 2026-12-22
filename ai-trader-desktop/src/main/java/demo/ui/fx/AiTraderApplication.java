package demo.ui.fx;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.workspace.ConnectionActions;
import com.aresstack.aitrader.application.workspace.ConnectionState;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Composition root: broker adapters, core perspectives, JavaFX projection and the main window. */
public final class AiTraderApplication extends Application {
    private ConnectionController connection;
    private AccountOverviewController accountOverview;
    private demo.ui.fx.account.OwnOrdersController ownOrders;
    private demo.ui.fx.account.TradeActivityController trades;
    private Perspectives perspectives;
    private FxPerspectives fxPerspectives;
    private PerspectiveHost host;
    private ExecutorService worker;
    private com.aresstack.aitrader.adapter.comdirect.informer.InformerCollector informer;
    private AutoCloseable indexWatchlists;
    private com.aresstack.aitrader.application.trading.desk.TradingDesk trading;
    private com.aresstack.aitrader.application.research.ResearchServices research;

    @Override public void stop() {
        if (indexWatchlists != null) {
            try { indexWatchlists.close(); } catch (Exception ignored) { }
        }
        if (host != null) host.close();
        if (fxPerspectives != null) fxPerspectives.close();
        if (perspectives != null) {
            try {
                perspectives.saveNow();
            } catch (RuntimeException ignored) {
                // Best effort on shutdown; the debounced save already ran for earlier changes.
            }
            perspectives.close();
        }
        if (research != null) research.close();
        if (trading != null) trading.close();
        if (ownOrders != null) ownOrders.close();
        if (trades != null) trades.close();
        if (accountOverview != null) accountOverview.close();
        if (connection != null) connection.close();
        if (informer != null) informer.close();
        if (worker != null) worker.shutdownNow();
    }

    @Override public void start(Stage stage) {
        var settings = new com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings();
        var vault = new com.aresstack.aitrader.adapter.keepass.KeePassLoginVault(
                Path.of(System.getProperty("user.home"), ".ai-trader", "keepass"),
                settings, new demo.ui.fx.connection.FxKeePassPairingCallback(stage));
        var locatorSettings = new com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings();
        var settingsDialog = new demo.ui.fx.connection.LoginSettingsDialog(settings, vault, locatorSettings);
        var broker = new com.aresstack.aitrader.adapter.comdirect.ComdirectConnection(vault, locatorSettings, settings::headless,
                () -> settings.keepAlive() ? java.time.Duration.ofMinutes(settings.keepAliveMinutes()) : null);
        connection = new ConnectionController(broker);
        accountOverview = new AccountOverviewController(broker.accountDataPort(), connection);
        ownOrders = new demo.ui.fx.account.OwnOrdersController(broker.accountDataPort(), accountOverview, connection);
        // Chart markers read the same own orders as the orders panel; positions come from the depot.
        trades = new demo.ui.fx.account.TradeActivityController(accountOverview, ownOrders.tradeActivity());
        var overview = new MarketOverview(broker.instrumentSearchPort(), broker.listingPort(),
                broker.historicalDataPort(), broker.marketDataPort(), broker.newsPort());
        worker = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "desktop-worker");
            thread.setDaemon(true);
            return thread;
        });
        Path home = dataDirectory();
        DiagnosticLog.install(home);
        demo.ui.fx.timeframe.TimeframeSettings.get().install(home.resolve("timeframes.json"));
        demo.ui.fx.informer.FinderDefaults.get().install(home.resolve("finder-defaults.json"));
        demo.ui.fx.window.SnapSettings.get().install(home.resolve("snap-layout.json"));
        var watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
        // Rule-based venue and chart defaults; the former single preferred exchange seeds the global rule.
        var defaults = new com.aresstack.aitrader.application.defaults.Defaults(
                new demo.ui.fx.workspace.JsonSelectionPolicyStore(home.resolve("defaults.json")),
                com.aresstack.aitrader.application.defaults.SelectionPolicy.defaults(SelectionDefaults.preferredExchange()));
        ListingPreference preference = defaults;
        var indicatorProfiles = new com.aresstack.aitrader.application.profiles.IndicatorProfiles(
                new demo.ui.fx.workspace.JsonIndicatorProfileStore(home.resolve("indicator-profiles.json")));
        settingsDialog.setIndicatorProfiles(indicatorProfiles);
        perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        var bus = new WorkspaceCommandBus(perspectives, overview, preference, watchlists, connectionActions())
                .withDefaults(defaults).withIndicatorProfiles(indicatorProfiles);
        connection.stateProperty().addListener((observable, oldValue, state) -> bus.connectionChanged(map(state)));
        fxPerspectives = new FxPerspectives(perspectives, bus);
        // Public Informer data: the stock project's Python collectors in GraalPy, Playwright as browser, JSON snapshots.
        java.nio.file.Path informerHome = home.resolve("informer");
        informer = new com.aresstack.aitrader.adapter.comdirect.informer.InformerCollector(informerHome.resolve("python"),
                () -> new com.aresstack.aitrader.adapter.comdirect.informer.PlaywrightBrowserBridge(true));
        var indexStore = new demo.ui.fx.informer.JsonIndexDataStore(informerHome);
        // A fresh installation starts with the bundled real collection; the market overview refreshes it when old.
        demo.ui.fx.informer.IndexSeed.installIfEmpty(indexStore);
        var indices = new com.aresstack.aitrader.application.IndexDirectory(informer, informer, indexStore);
        // Security information and derivative finders: the same Playwright browser; customer-only pages use the login's web session.
        var securityReader = new com.aresstack.aitrader.adapter.comdirect.informer.InformerSecurityInfo(
                session -> new com.aresstack.aitrader.adapter.comdirect.informer.PlaywrightBrowserBridge(true, session), broker::webSession);
        var securityInfo = new com.aresstack.aitrader.application.SecurityInformation(securityReader,
                new demo.ui.fx.informer.JsonSecurityInfoStore(informerHome),
                () -> settings.informerRefreshDays() == 0 ? null : java.time.Duration.ofDays(settings.informerRefreshDays()));
        var derivativePort = new com.aresstack.aitrader.adapter.comdirect.informer.InformerDerivativeFinder(
                () -> new com.aresstack.aitrader.adapter.comdirect.informer.PlaywrightBrowserBridge(true));
        var derivatives = new com.aresstack.aitrader.application.DerivativeFinder(derivativePort);
        // The trading system: plans, costs, derivatives, strategies, history. Drafts and simulations only.
        trading = TradingDeskAssembly.create(home.resolve("trading"), worker, broker,
                () -> accountOverview.selectedProperty().get(), ownOrders.feed(), securityReader, derivativePort, securityInfo);
        var context = new DesktopContext(overview, new LiveNews(broker.newsPort()),
                new ReadNewsArticle(broker.newsArticlePort()), watchlists, accountOverview, connection, preference, worker, indices,
                broker.orderCapabilitiesPort(), liveTrading(), ownOrders, trades, indicatorProfiles,
                new com.aresstack.aitrader.application.timesales.TimeAndSales(broker.tickHistoryPort()),
                securityInfo, derivatives, trading, ResearchAssembly.services());
        // Research features: screener, sectors, map, calendar, news, ETF screener, quote sources.
        research = context.research();
        ResearchAssembly.install(context, home.resolve("research"), broker);
        // Index watchlists follow newly collected members; a fresh installation gets the presets.
        indexWatchlists = demo.ui.fx.informer.IndexWatchlistSupport.follow(context);
        host = new PerspectiveHost(context, fxPerspectives);
        var shortcuts = new com.aresstack.aitrader.application.shortcut.Shortcuts(
                com.aresstack.aitrader.application.shortcut.DeskShortcuts.catalog(),
                new demo.ui.fx.workspace.JsonShortcutStore(home.resolve("shortcuts.json")));
        settingsDialog.withShortcuts(shortcuts);
        new MainWindow(context, fxPerspectives, host, () -> settingsDialog.show(stage), shortcuts).show(stage);
        bus.restoreAllSelections();
        handleArguments(stage, broker);
    }

    /**
     * LiveTrading quote requests. The comdirect quote interface is not verified yet, so the real
     * connection offers none; -Daitrader.livetrading=demo shows synthetic quotes for UI work.
     * Binding acceptance stays disabled in every case.
     */
    private static com.aresstack.aitrader.application.livetrading.LiveTrading liveTrading() {
        if (!"demo".equals(System.getProperty("aitrader.livetrading"))) {
            return com.aresstack.aitrader.application.livetrading.LiveTrading.unavailable();
        }
        return new com.aresstack.aitrader.application.livetrading.LiveTrading(
                new com.aresstack.aitrader.adapter.demo.DemoLiveTrading(),
                com.aresstack.aitrader.application.port.QuoteAcceptancePort.disabled(), java.time.Clock.systemUTC(),
                com.aresstack.aitrader.application.livetrading.LiveTrading.DEFAULT_RESPONSE_TIMEOUT);
    }

    private ConnectionActions connectionActions() {
        return new ConnectionActions() {
            @Override public void connect() { Platform.runLater(connection::connect); }
            @Override public void disconnect() { Platform.runLater(connection::disconnect); }
        };
    }

    private static ConnectionState map(ConnectionController.State state) {
        return switch (state) {
            case CONNECTED -> ConnectionState.CONNECTED;
            case CONNECTING, RECONNECTING -> ConnectionState.CONNECTING;
            case DISCONNECTING -> ConnectionState.DISCONNECTING;
            default -> ConnectionState.DISCONNECTED;
        };
    }

    /** Resolve the local data directory; the system property supports isolated test runs. */
    static Path dataDirectory() {
        String configured = System.getProperty("aitrader.home");
        return configured != null && !configured.isBlank() ? Paths.get(configured)
                : Paths.get(System.getProperty("user.home"), ".ai-trader");
    }

    private void handleArguments(Stage stage, com.aresstack.aitrader.adapter.comdirect.ComdirectConnection broker) {
        List<String> arguments = getParameters().getRaw();
        if (arguments.contains("--inspect-account-schema")) {
            connection.stateProperty().addListener((observable, oldState, newState) -> {
                if (newState == ConnectionController.State.CONNECTED) {
                    fxPerspectives.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.PORTFOLIO, true));
                    Thread probe = new Thread(() -> {
                        try {
                            System.out.println("SANITIZED_SCHEMA_BEGIN");
                            System.out.print(broker.inspectAccountStructure());
                            System.out.println("SANITIZED_SCHEMA_END");
                        } catch (RuntimeException failure) {
                            System.out.println("SANITIZED_SCHEMA_ERROR");
                        }
                    }, "account-schema-probe");
                    probe.setDaemon(true);
                    probe.start();
                } else if (oldState == ConnectionController.State.CONNECTING
                        && newState == ConnectionController.State.DISCONNECTED) {
                    String detail = connection.messageProperty().get();
                    String category = detail != null && detail.contains("Headless") ? "headless"
                            : detail != null && detail.contains("KeePass") ? "keepass"
                            : detail != null && detail.contains("Browser") ? "browser"
                            : detail != null && detail.contains("TBMX") ? "transport" : "other";
                    System.out.println("SANITIZED_SCHEMA_LOGIN_FAILED: " + category);
                    stage.close();
                    Platform.exit();
                }
            });
            Platform.runLater(connection::connect);
        }
        if (arguments.contains("--smoke-test")) Platform.runLater(() -> smokeTest(stage));
    }

    /** Switch through the built-in perspectives, open the order tool, then exit with a verdict. */
    private void smokeTest(Stage stage) {
        try {
            // A stored set may predate newer templates; only the perspective added here is counted.
            int before = perspectives.ids().size();
            fxPerspectives.execute(new WorkspaceCommand.ActivatePerspective("trading"))
                    .thenCompose(ignored -> fxPerspectives.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true)))
                    .thenCompose(ignored -> fxPerspectives.execute(new WorkspaceCommand.CreatePerspective("Smoke", "analysis")))
                    .whenComplete((result, failure) -> Platform.runLater(() -> {
                        host.applyCss();
                        host.layout();
                        var state = fxPerspectives.active().state();
                        var failed = new java.util.ArrayList<String>();
                        if (failure != null) failed.add("command failed: " + failure);
                        if (!stage.isShowing()) failed.add("stage not showing");
                        if (!"Smoke".equals(state.name())) failed.add("active perspective is " + state.name());
                        int open = host.active().panels().openPanelCount();
                        if (open != 2) failed.add("open central panels: " + open + " instead of 2");
                        if (!state.isToolOpen(com.aresstack.aitrader.application.workspace.PanelKind.WATCHLIST)) failed.add("watchlist tool not open");
                        if (perspectives.ids().size() != before + 1) failed.add("perspectives: " + perspectives.ids() + " instead of " + before + " + 1");
                        boolean ok = failed.isEmpty();
                        System.out.println(ok ? "JAVA_FX_SMOKE_OK: perspectives, tool windows, chart, order tool"
                                : "JAVA_FX_SMOKE_FAILED: " + failed + " state=" + state);
                        fxPerspectives.execute(new WorkspaceCommand.ClosePerspective(state.perspectiveId()))
                                .whenComplete((closed, error) -> Platform.runLater(() -> {
                                    // The debounced store would miss the close before the exit; no "Smoke" residue stays behind.
                                    perspectives.saveNow();
                                    host.close();
                                    stage.close();
                                    Platform.exit();
                                    if (!ok) System.exit(1);
                                }));
                    }));
        } catch (RuntimeException failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
