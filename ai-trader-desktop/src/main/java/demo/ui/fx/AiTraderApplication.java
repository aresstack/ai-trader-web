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
    private com.aresstack.aitrader.application.practice.PracticeBroker practice;
    private Perspectives perspectives;
    private FxPerspectives fxPerspectives;
    private PerspectiveHost host;
    private ExecutorService worker;
    private AutoCloseable sourceResources;
    private DesktopContext context;
    private AutoCloseable indexWatchlists;
    private com.aresstack.aitrader.application.trading.desk.TradingDesk trading;
    private com.aresstack.aitrader.application.research.ResearchServices research;
    private com.aresstack.aitrader.adapter.demo.app.DemoBroker demoBroker;
    private java.util.concurrent.CompletableFuture<AutoCloseable> toolServer;
    private demo.ui.fx.setup.BackupDesk backups;
    private com.aresstack.aitrader.application.tools.DeskToolbox toolbox;

    /** The tools of the desk, as assistants see them; for tests. */
    public com.aresstack.aitrader.application.tools.DeskToolbox toolbox() {
        return toolbox;
    }

    /** The services of the running application, for tests that drive the assembled program. */
    DesktopContext context() { return context; }

    /** The invented broker of the demo mode, for tests that move its prices; null in a normal start. */
    com.aresstack.aitrader.adapter.demo.app.DemoBroker demoBroker() { return demoBroker; }

    /** The perspectives of the running application, for tests that drive the assembled program. */
    FxPerspectives workspaces() { return fxPerspectives; }

    /** The same perspectives as they are on the screen, for tests that look into their windows. */
    PerspectiveHost desk() { return host; }

    @Override public void stop() {
        // An error can no longer be shown from here on: its dialog would keep the program from ending.
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> java.util.logging.Logger.getLogger(AiTraderApplication.class.getName())
                .log(java.util.logging.Level.WARNING, "While the program was ending, on " + thread.getName(), failure));
        // A start from now on waits until this run has ended, instead of being sent to a window that is gone.
        demo.ui.fx.setup.RunningCopy.current().ifPresent(demo.ui.fx.setup.RunningCopy::close);
        // Before the stores are closed that a copy may just be made of.
        if (backups != null) backups.close();
        demo.ui.fx.setup.access.Accesses.use(null);
        // The engine behind the advisors' figures runs a thread of its own that would keep the program alive.
        demo.ui.fx.assistant.AdvisorFigure.shutdown();
        // Still starting, it is closed as soon as it runs.
        if (toolServer != null) toolServer.thenAccept(server -> {
            if (server != null) try { server.close(); } catch (Exception ignored) { }
        });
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
        demo.ui.fx.ui.ColumnMemory.get().flush();
        if (research != null) research.close();
        // The practice account reads its prices from the trading system and writes its books when it closes.
        if (practice != null) {
            practice.close();
            demo.ui.fx.account.AccountDisplay.practice(null);
        }
        if (trading != null) trading.close();
        if (ownOrders != null) ownOrders.close();
        if (trades != null) trades.close();
        if (accountOverview != null) accountOverview.close();
        if (connection != null) connection.close();
        if (sourceResources != null) {
            try { sourceResources.close(); } catch (Exception ignored) { }
        }
        if (worker != null) worker.shutdownNow();
    }

    @Override public void start(Stage stage) {
        // Own icon in every window, and on Windows an own task bar button instead of Java's; both before the first window.
        demo.ui.fx.window.NativeWindows.identifyProcess();
        demo.ui.fx.theme.ProgramSize.started();
        demo.ui.fx.ui.AppIcon.install();
        demo.ui.fx.ui.AppIcon.apply(stage);
        // The demo mode replaces every outside source at once; it must be decided before anything reads the data directory.
        List<String> arguments = getParameters() == null ? List.of() : getParameters().getRaw();
        boolean demoMode = DemoMode.requested(arguments);
        if (demoMode) DemoMode.activate();
        worker = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "desktop-worker");
            thread.setDaemon(true);
            return thread;
        });
        Path home = dataDirectory();
        // Opened by the entry point already, which brings back a state that was put ready; a test starts here.
        backups = demo.ui.fx.setup.BackupDesk.open(home, demoMode);
        EarlyStart.begin(home, worker);
        // The window comes first, empty, and what belongs into it after that: nobody has to wonder whether the program starts.
        var frame = demo.ui.fx.shell.ProgramFrame.open(stage, home.resolve("window.json"));
        if (getParameters() != null) {
            frame.whenPainted(() -> assembleOrEnd(frame, home, arguments, demoMode));
            return;
        }
        // A test looks into the windows as soon as this method returns, and finds them by their names.
        assemble(frame, home, arguments, demoMode);
        host.active().complete();
        frame.scene().getRoot().applyCss();
        frame.scene().getRoot().layout();
    }

    /** A program without its parts is of no use: the user reads that it did not start and where the reason is written. */
    private void assembleOrEnd(demo.ui.fx.shell.ProgramFrame frame, Path home, List<String> arguments, boolean demoMode) {
        demo.ui.fx.shell.StartStep.WINDOW.reached();
        try {
            assemble(frame, home, arguments, demoMode);
            demo.ui.fx.shell.StartStep.DESK.reached();
        } catch (RuntimeException | Error failure) {
            java.util.logging.Logger.getLogger(AiTraderApplication.class.getName())
                    .log(java.util.logging.Level.SEVERE, "The program could not start", failure);
            if (arguments.contains("--smoke-test")) System.exit(1);
            new FxErrorHandler(frame.stage(), null).couldNotStart(DiagnosticLog.install(home));
            Platform.exit();
        }
    }

    private void assemble(demo.ui.fx.shell.ProgramFrame frame, Path home, List<String> arguments, boolean demoMode) {
        Stage stage = frame.stage();
        // The advisors appear as their portraits; during a call the one on the phone stands there as a live figure.
        demo.ui.fx.assistant.AdvisorFigure.install();
        // The whiteboard's sheet is kept as an SVG file; named before any window is restored.
        demo.ui.fx.whiteboard.WhiteboardDesk.install(home);
        var settings = new com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings();
        var vault = new com.aresstack.aitrader.adapter.keepass.KeePassLoginVault(
                Path.of(System.getProperty("user.home"), ".ai-trader", "keepass"),
                settings, new demo.ui.fx.connection.FxKeePassPairingCallback(stage));
        var locatorSettings = new com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings();
        // The login vault and the broker connection are only built for a normal start; the demo needs neither.
        AppSources sources = demoMode
                ? AppSources.demo(com.aresstack.aitrader.adapter.demo.app.DemoBroker.create(
                        new com.aresstack.aitrader.application.trading.desk.TradingEnvironment(
                                com.aresstack.aitrader.domain.trading.TradingMode.DEMO, DemoMode.clock(), worker)))
                : AppSources.live(new com.aresstack.aitrader.adapter.comdirect.ComdirectConnection(vault, locatorSettings, settings::headless,
                        () -> settings.keepAlive() ? java.time.Duration.ofMinutes(settings.keepAliveMinutes()) : null), home.resolve("informer"));
        demoBroker = sources.demo();
        sourceResources = sources.resources();
        connection = new ConnectionController(sources.session());
        // The practice accounts stand next to the bank's depots in every window. They have a broker of their own
        // that knows no connection; its prices reach it below, once there is a trading system.
        java.time.Clock practiceClock = demoMode ? DemoMode.clock() : java.time.Clock.systemDefaultZone();
        var practiceStore = com.aresstack.aitrader.adapter.local.practice.PracticeStorage.accounts(home.resolve("practice"));
        // The demo shows filled windows from its first start; everybody else begins with untouched play money.
        if (demoMode && practiceStore.nextNumber() == 1) practiceStore.save(com.aresstack.aitrader.adapter.demo.app.DemoPractice.account(practiceClock));
        practice = com.aresstack.aitrader.application.practice.PracticeBroker.running(practiceStore, practiceClock);
        demo.ui.fx.account.AccountDisplay.practice(practice);
        var accounts = new com.aresstack.aitrader.application.practice.RoutedAccounts(sources.accounts(), practice);
        accountOverview = new AccountOverviewController(accounts, practice, connection);
        ownOrders = new demo.ui.fx.account.OwnOrdersController(accounts, accountOverview, connection);
        // Chart markers read the same own orders as the orders panel; positions come from the depot.
        trades = new demo.ui.fx.account.TradeActivityController(accountOverview, ownOrders.tradeActivity());
        // The broker lists its hits in no order and leaves well-known instruments out; the demo's are all invented.
        var instruments = new com.aresstack.aitrader.application.search.RankedInstrumentSearch(sources.instruments(), demoMode
                ? com.aresstack.aitrader.application.search.InstrumentDirectory::empty
                : com.aresstack.aitrader.application.search.InstrumentDirectory::bundled);
        var overview = new MarketOverview(instruments, sources.listings(),
                demoMode ? sources.history() : new com.aresstack.aitrader.application.chart.IntradayHistory(
                        sources.history(), sources.ticks()), sources.quotes(), sources.news());
        DiagnosticLog.install(home);
        UiStallWatch.start();
        LayoutWatch.start();
        demo.ui.fx.timeframe.TimeframeSettings.get().install(home.resolve("timeframes.json"));
        demo.ui.fx.informer.FinderDefaults.get().install(home.resolve("finder-defaults.json"));
        demo.ui.fx.research.evidence.PatternPreferences.get().install(home.resolve("patterns.json"));
        demo.ui.fx.window.SnapSettings.get().install(home.resolve("snap-layout.json"));
        demo.ui.fx.ui.ColumnMemory.get().install(home.resolve("table-columns.json"));
        demo.ui.fx.chart.ChartMemory.get().install(home.resolve("chart-memory"));
        var watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
        // The venue every window starts with: the one preferred in the settings, else by the rules; and the chart defaults.
        String formerVenue = SelectionDefaults.formerPreferredExchange();
        var defaults = new com.aresstack.aitrader.application.defaults.Defaults(
                new demo.ui.fx.workspace.JsonSelectionPolicyStore(home.resolve("defaults.json"), formerVenue),
                com.aresstack.aitrader.application.defaults.SelectionPolicy.defaults("FRA").withPreferredExchange(formerVenue),
                new com.aresstack.aitrader.application.venue.LiquidVenues((listing, request) -> overview.history(listing, request).candles(),
                        overview::marketData, practiceClock));
        ListingPreference preference = defaults;
        // The former indicator profiles are read once and go on as templates that hold the indicators alone.
        var chartTemplates = new com.aresstack.aitrader.application.chart.template.ChartTemplates(
                new demo.ui.fx.workspace.JsonChartTemplateStore(home.resolve("chart-templates.json"), home.resolve("indicator-profiles.json"),
                        demo.ui.fx.chart.StarterTemplates.all()));
        perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        // An invented watchlist first: its first entry is what the perspectives start with.
        if (demoMode) {
            DemoMode.fillWatchlist(watchlists, sources.demo());
            DemoMode.fillDepot(sources.demo());
        }
        perspectives.load(watchlists.firstEntry().map(entry -> new com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference(
                entry.listing().instrumentId(), entry.instrumentName(), entry.listing().id().value()))
                .orElse(com.aresstack.aitrader.application.workspace.StartInstrument.DAX));
        var bus = new WorkspaceCommandBus(perspectives, overview, preference, watchlists, connectionActions())
                .withDefaults(defaults).withChartTemplates(chartTemplates);
        connection.stateProperty().addListener((observable, oldValue, state) -> bus.connectionChanged(map(state)));
        fxPerspectives = new FxPerspectives(perspectives, bus);
        // Index data (public Informer pages, or the demo indexes) as JSON snapshots.
        java.nio.file.Path informerHome = home.resolve("informer");
        var indexStore = new demo.ui.fx.informer.JsonIndexDataStore(informerHome);
        var indices = new com.aresstack.aitrader.application.IndexDirectory(sources.indexCatalog(), sources.indexMembers(), indexStore);
        if (demoMode) {
            // The demo never shows the bundled real collection next to invented prices.
            DemoMode.fillIndexes(indices);
        } else {
            // A fresh installation starts with the bundled real collection; the market overview refreshes it when old.
            demo.ui.fx.informer.IndexSeed.installIfEmpty(indexStore);
        }
        var securityReader = sources.securityInfo();
        var securityInfo = new com.aresstack.aitrader.application.SecurityInformation(securityReader,
                new demo.ui.fx.informer.JsonSecurityInfoStore(informerHome),
                () -> settings.informerRefreshDays() == 0 ? null : java.time.Duration.ofDays(settings.informerRefreshDays()));
        var derivativePort = sources.finders();
        var derivatives = new com.aresstack.aitrader.application.DerivativeFinder(derivativePort);
        // The trading system: plans, costs, derivatives, strategies, history. Drafts and simulations only.
        // In the demo the desk reads the same market and depot as chart, watchlist and depot window.
        // Exchange rates for every window and calculation: the pairs of the connection, else the reference rates of the ECB.
        var tradingHome = home.resolve("trading");
        var tradingEnvironment = demoMode ? sources.demo().environment() : TradingDeskAssembly.environment(worker);
        var rates = demo.ui.fx.research.sources.RateReaders.exchange(tradingHome, tradingEnvironment);
        if (demoMode) {
            trading = TradingDeskAssembly.create(tradingEnvironment, tradingHome,
                    TradingDeskAssembly.quoting(rates, sources.demo().tradingData()), rates);
            accountOverview.bankAccountProperty().addListener((observable, before, account) -> sources.demo().selectAccount(account));
        } else {
            // Plans and monitoring work with the depot of the bank, also while the user looks at a practice account.
            trading = TradingDeskAssembly.create(tradingEnvironment, tradingHome, rates, sources.comdirect(),
                    () -> accountOverview.bankAccountProperty().get(), ownOrders.feed(), securityReader, derivativePort, securityInfo);
        }
        practice.attach(new com.aresstack.aitrader.application.practice.DeskPracticeMarket(trading.data(), trading.costs(), trading.derivatives(),
                () -> research == null ? com.aresstack.aitrader.application.product.ProductLinks.none()
                        : research.findOr(com.aresstack.aitrader.application.product.ProductLinks.class, com.aresstack.aitrader.application.product.ProductLinks.none()),
                rates, TradingDeskAssembly.dividends(securityInfo, rates), practiceClock, demoMode ? exchange -> DemoMode.tradingHours() : null));
        // Nothing is known before the login: what the practice account looked for in vain, it looks for again then.
        rates.onChange(practice::lookAgain);
        connection.stateProperty().addListener((observable, before, state) -> {
            if (state == ConnectionController.State.CONNECTED) practice.lookAgain();
        });
        context = new DesktopContext(overview, new LiveNews(sources.news()),
                new ReadNewsArticle(sources.articles()), watchlists, accountOverview, connection, preference, worker, indices,
                sources.orderCapabilities(), liveTrading(sources, worker), ownOrders, trades, chartTemplates,
                // The trade list counts its window back from the demo's time when that clock is frozen.
                demoMode ? new com.aresstack.aitrader.application.timesales.TimeAndSales(sources.ticks(),
                        DemoMode.clock().withZone(java.time.ZoneId.systemDefault()))
                        : new com.aresstack.aitrader.application.timesales.TimeAndSales(sources.ticks()),
                securityInfo, derivatives, trading, ResearchAssembly.services());
        // Research features: screener, sectors, map, calendar, news, ETF screener, quote sources.
        research = context.research();
        backups.provide(research);
        research.provide(com.aresstack.aitrader.application.currency.CurrencyRates.class, rates);
        research.provide(demo.ui.fx.workspace.ActiveDesk.class, fxPerspectives::active);
        // Orders: the demo sends to its simulated order book; a real connection reads costs and stays locked.
        // A practice account has a counter of its own at this desk, which reaches the practice broker alone.
        java.util.function.Supplier<com.aresstack.aitrader.domain.AccountId> depot = () -> accountOverview.selectedProperty().get();
        OrderDesk orderDesk = (demoMode
                ? OrderDesk.simulated(sources.orderCosts(), sources.demo().orderTradingPort(), depot, DemoMode.clock())
                : OrderDesk.locked(sources.orderCosts(), sources.orderTrading(), depot, java.time.Clock.systemDefaultZone(),
                        "Orderaufgabe gesperrt")).withPractice(practice, practiceClock);
        research.provide(OrderDesk.class, orderDesk);
        if (demoMode) research.provide(com.aresstack.aitrader.analysis.contribution.IndexWeightPort.class, DemoMode.indexWeights());
        if (demoMode) research.provide(com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket.class, demoBroker.supply().market());
        // The tools of the advisors, before the features: each one registers its own (ResearchSetup.tools).
        var toolbox = demo.ui.fx.assistant.DeskTools.create(stage, fxPerspectives);
        research.provide(com.aresstack.aitrader.application.tools.DeskToolbox.class, toolbox);
        demo.ui.fx.practice.PracticeFeature.install(context, practice, orderDesk, () -> fxPerspectives.active(), ChartPreferences::tradeLayers, practiceClock);
        ResearchAssembly.install(context, home.resolve("research"), sources.comdirect());
        // The demo starts with what a program in use has long seen: how closely its venues quote while the home exchange trades.
        if (demoMode) research.find(com.aresstack.aitrader.application.exchanges.SpreadMemory.class)
                .ifPresent(memory -> memory.before(sources.demo().supply().market()::usualSpread));
        // "Handelsplan" and "Strategien prüfen" in the right-click menu of every security.
        demo.ui.fx.trading.TradingActions.install(context, fxPerspectives::active);
        // Index watchlists follow newly collected members; a fresh installation gets the presets.
        indexWatchlists = demo.ui.fx.informer.IndexWatchlistSupport.follow(context);
        // Their members, and those of every other index, are read again every week without anybody asking.
        if (!demoMode) demo.ui.fx.informer.MarketDataUpdates.keepCurrent(context);
        // The advisors answer with the model chosen in the assistant's settings; the demo asks no outside service.
        // Before the windows are built: the advisor window shows the conversations kept from earlier runs.
        if (demoMode) demo.ui.fx.assistant.Staff.demo(home);
        else demo.ui.fx.assistant.Staff.install(home);
        // Every login and key the program can use: the settings show them, and a window that lacks one leads there.
        var intel = demo.ui.fx.research.news.MarketIntel.get();
        var models = demoMode ? demo.ui.fx.setup.access.DemoModels.settings(home) : demo.ui.fx.assistant.Staff.settings();
        var accesses = demoMode ? demo.ui.fx.setup.access.Accesses.demo(connection, intel.sources(), models, worker)
                : demo.ui.fx.setup.access.Accesses.live(new demo.ui.fx.setup.access.KeePassAccess.Coupling(vault::paired,
                        vault::pairAndListTitles, vault::listTitles, vault::unpair), connection, intel,
                        demo.ui.fx.connection.AccessKeys.shared(), demo.ui.fx.research.screener.ScreenerDesk.get().access(),
                        models, worker);
        research.provide(demo.ui.fx.setup.access.Accesses.class, accesses);
        demo.ui.fx.setup.access.Accesses.use(accesses);
        host = new PerspectiveHost(context, fxPerspectives);
        var shortcuts = new com.aresstack.aitrader.application.shortcut.Shortcuts(
                com.aresstack.aitrader.application.shortcut.DeskShortcuts.catalog(
                        kind -> demo.ui.fx.research.ResearchPanels.offered(context, kind)),
                new demo.ui.fx.workspace.JsonShortcutStore(home.resolve("shortcuts.json")));
        var settingsPages = new demo.ui.fx.settings.SettingsPages(settings, accesses, locatorSettings)
                .chartTemplates(chartTemplates).defaults(defaults).shortcuts(shortcuts)
                .trader(research.find(com.aresstack.aitrader.application.trader.TraderProfiles.class).orElse(null)).backups(backups)
                .fees(new com.aresstack.aitrader.adapter.local.cost.JsonFeeTariffSource(home.resolve("trading")), java.time.Clock.systemDefaultZone(), demoMode)
                .advisors(new demo.ui.fx.settings.AdvisorChoices(models, demoMode ? demo.ui.fx.setup.access.DemoModels.services()
                        : demo.ui.fx.setup.access.ModelAccess.Services.outside(), demo.ui.fx.assistant.Staff.voice(),
                        demo.ui.fx.assistant.AdvisorHabits.shared()));
        var settingsWindow = new demo.ui.fx.settings.SettingsWindow(settingsPages::create);
        var setup = new demo.ui.fx.settings.SetupWindow(settingsPages::steps, backups);
        settingsPages.setUp(() -> setup.again(stage));
        // A window that needs a setting opens the page it is on.
        research.provide(demo.ui.fx.settings.SettingsWindow.class, settingsWindow);
        research.find(com.aresstack.aitrader.application.search.ProgramSearch.class).ifPresent(search -> search.register("settings", 400,
                () -> settingsPages.entries(page -> settingsWindow.show(stage, page))));
        accesses.openWith((owner, id) -> settingsWindow.show(owner, "access/access-" + id));
        research.find(demo.ui.fx.notify.NoticeCenter.class).ifPresent(notices -> {
            settingsPages.notices(demo.ui.fx.notify.NoticeSettings.get(), notices.systemProblem());
            notices.settings(() -> settingsWindow.show(stage, "notices"));
        });
        research.find(com.aresstack.aitrader.application.background.BackgroundModel.class).ifPresent(settingsPages::background);
        research.find(com.aresstack.aitrader.application.product.ProductMemory.class).ifPresent(settingsPages::products);
        research.find(com.aresstack.aitrader.application.analysts.RatingWeight.class).ifPresent(settingsPages::ratings);
        research.find(demo.ui.fx.research.daily.Newsroom.class).ifPresent(room -> settingsPages.daily(room.preferences(), () -> room.reports().quote(room.reports().fitting())));
        research.find(demo.ui.fx.research.background.BackgroundNotices.class).ifPresent(notices ->
                notices.settings(() -> settingsWindow.show(stage, "advisors/background-cents")));
        var mainWindow = new MainWindow(context, fxPerspectives, host, () -> settingsWindow.show(stage), shortcuts);
        mainWindow.show(frame);
        demo.ui.fx.setup.SecondStart.watch(stage, research.find(demo.ui.fx.notify.NoticeCenter.class), java.time.Clock.systemUTC());
        backups.start(context, () -> Platform.runLater(() -> settingsWindow.show(stage, "backup")));
        // "Etwas stimmt nicht": what an unexpected error leads to, and what the menu offers.
        demo.ui.fx.setup.report.ProblemReports.attach(mainWindow, stage, context, fxPerspectives, intel.sources(), home, demoMode);
        // Hypotheses, analysis methods and stored reports for assistants, the same the analysis window shows.
        research.find(com.aresstack.aitrader.application.insight.Insights.class).ifPresent(insights ->
                com.aresstack.aitrader.application.insight.InsightTools.register(toolbox, insights));
        // News, mandatory announcements, interest rates and single articles for US companies, straight from the sources.
        research.find(com.aresstack.aitrader.application.context.MarketContext.class).ifPresent(marketContext ->
                com.aresstack.aitrader.application.context.ContextTools.register(toolbox, marketContext));
        // Business figures and analysts' ratings of every share, joined from the companies' own reports and the broker's pages.
        demo.ui.fx.informer.CompanyDesk.register(toolbox, context, !demoMode);
        // Prices without any window, by name, WKN, ISIN or symbol.
        demo.ui.fx.assistant.DataTools.register(toolbox, context, demoMode ? DemoMode.clock() : java.time.Clock.systemUTC());
        // Standing news subscriptions: an advisor orders what it needs, with its reason; the user sees and cancels them.
        research.find(com.aresstack.aitrader.application.subscriptions.NewsSubscriptions.class).ifPresent(subscriptions ->
                com.aresstack.aitrader.application.subscriptions.SubscriptionTools.register(toolbox, subscriptions));
        // An advisor opens, reads and operates the windows and frames what it talks about.
        demo.ui.fx.present.ViewTools.register(toolbox, fxPerspectives, host, overview);
        demo.ui.fx.present.Stagehand.get().guide(new demo.ui.fx.settings.SettingsGuide(settingsWindow, () -> stage));
        // The whiteboard: an advisor draws with SVG, and drawing brings its window on screen.
        demo.ui.fx.whiteboard.WhiteboardDesk.tools(toolbox, this::showWhiteboard);
        // Something attached for an advisor (right-click on a chart pattern) brings the advisor window on screen;
        // its suggestions name the window the user worked in last.
        var composer = demo.ui.fx.assistant.AdvisorComposer.get();
        composer.setOpener(() -> show(com.aresstack.aitrader.application.workspace.PanelKind.ASSISTANT));
        composer.setViews(id -> demo.ui.fx.assistant.AskAboutInstrument.view(research, fxPerspectives.of(id).state(), id));
        // The trading school: help for each window, and lessons that are shown in the real windows.
        demo.ui.fx.research.school.SchoolFeature.attach(context, stage, fxPerspectives, host, mainWindow.shortcuts(),
                () -> show(com.aresstack.aitrader.application.workspace.PanelKind.SCHOOL));
        this.toolbox = toolbox;
        demo.ui.fx.assistant.Staff.tools(toolbox);
        // Nobody at the windows waits for it: the server is only there for assistants outside the program.
        toolServer = java.util.concurrent.CompletableFuture.supplyAsync(() -> demo.ui.fx.assistant.DeskServer.startIfWanted(home, toolbox), worker);
        bus.restoreAllSelections();
        host.showOutside();
        if (demoMode) startDemo(stage, sources.demo());
        else if (arguments.isEmpty()) demo.ui.fx.setup.FirstStart.open(home).ifPresent(first ->
                Platform.runLater(() -> setup.begin(stage, first, this::welcome)));
        handleArguments(stage, arguments, overview, sources.comdirect());
    }

    /** After the setup the user finds the day on the screen. */
    private void welcome() {
        var today = com.aresstack.aitrader.application.workspace.PanelKind.TODAY;
        if (demo.ui.fx.research.ResearchPanels.offered(context, today)) show(today);
    }

    /**
     * Brings the whiteboard on screen, wherever the user keeps it: in the middle or in a side column. A tool's
     * thread waits until it is there; the UI thread, e.g. a button, does not wait for itself.
     */
    private void showWhiteboard() {
        show(com.aresstack.aitrader.application.workspace.PanelKind.WHITEBOARD);
    }

    /** Brings the one window of this kind on screen, in the middle or in a side column, and opens it if need be. */
    private void show(com.aresstack.aitrader.application.workspace.PanelKind kind) {
        var workspaces = fxPerspectives;
        var shown = workspaces.execute(com.aresstack.aitrader.application.workspace.WorkspaceCommand.OpenPanel
                .of(kind)).thenAccept(result -> {
            String id = result.reference();
            if (id == null) return;
            Platform.runLater(() -> {
                var state = workspaces.active().state();
                var panel = state.panel(id).orElse(null);
                if (panel == null) return;
                if (state.inCenter(id)) {
                    if (panel.minimized()) workspaces.execute(new com.aresstack.aitrader.application.workspace.WorkspaceCommand.MinimizePanel(id, false));
                    workspaces.execute(new com.aresstack.aitrader.application.workspace.WorkspaceCommand.FocusPanel(id));
                } else if (!state.tools().isOpen(id)) {
                    workspaces.execute(new com.aresstack.aitrader.application.workspace.WorkspaceCommand.ShowTool(id, true));
                }
            });
        });
        if (Platform.isFxApplicationThread()) return;
        try {
            shown.get(20, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception unopened) {
            // The drawing still lands on the board; the window shows it when the user opens it.
        }
    }

    /** The demo connects by itself and says what it is. */
    private void startDemo(Stage stage, com.aresstack.aitrader.adapter.demo.app.DemoBroker broker) {
        stage.setTitle(stage.getTitle() + " · Demo-Modus (erfundene Daten, keine Anmeldung)");
        if (DemoMode.clockRuns()) broker.start(java.time.Duration.ofSeconds(2));
        if (DemoMode.connects()) Platform.runLater(connection::connect);
    }

    /**
     * LiveTrading quote requests. The real connection has its adapter, but price requests and their
     * acceptance are locked there, so it offers no venue; -Daitrader.livetrading=demo shows
     * synthetic quotes for UI work. Binding acceptance stays disabled in every case.
     */
    private com.aresstack.aitrader.application.livetrading.LiveTrading liveTrading(AppSources sources, java.util.concurrent.Executor worker) {
        if ("demo".equals(System.getProperty("aitrader.livetrading"))) {
            return new com.aresstack.aitrader.application.livetrading.LiveTrading(
                    new com.aresstack.aitrader.adapter.demo.DemoLiveTrading(),
                    com.aresstack.aitrader.application.port.QuoteAcceptancePort.disabled(), java.time.Clock.systemUTC(),
                    com.aresstack.aitrader.application.livetrading.LiveTrading.DEFAULT_RESPONSE_TIMEOUT);
        }
        if (sources.comdirect() == null) return com.aresstack.aitrader.application.livetrading.LiveTrading.unavailable();
        // While the user practises there is no depot a quote could be asked for.
        return sources.comdirect().liveTrading(() -> accountOverview.practising() ? null : accountOverview.selectedProperty().get(), worker);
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

    private void handleArguments(Stage stage, List<String> arguments, MarketOverview overview, com.aresstack.aitrader.adapter.comdirect.ComdirectConnection broker) {
        if (arguments.contains("--inspect-account-schema") && broker != null) {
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
                    String category = detail != null && detail.contains("KeePass") ? "keepass"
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
        // Diagnostics runs: connect right after the start, as a click on the connection indicator would.
        if (arguments.contains("--connect")) Platform.runLater(connection::connect);
        // --select=<query>[:<exchange>[,<exchange>...]] opens, once connected, one chart of the instrument per
        // exchange with one-minute candles of the day, so the data supply can be checked without a mouse.
        arguments.stream().filter(argument -> argument.startsWith("--select=")).findFirst().ifPresent(argument -> {
            String[] parts = argument.substring("--select=".length()).split(":", 2);
            List<String> exchanges = parts.length > 1 ? List.of(parts[1].split(",")) : List.of("");
            connection.stateProperty().addListener((observable, oldState, newState) -> {
                if (newState != ConnectionController.State.CONNECTED || oldState == ConnectionController.State.RECONNECTING) return;
                Thread.ofVirtual().name("diagnostics-select").start(() -> openForDiagnostics(overview, parts[0], exchanges));
            });
        });
    }

    private void openForDiagnostics(MarketOverview overview, String query, List<String> exchanges) {
        try {
            var found = overview.search(query);
            if (found.isEmpty()) {
                System.out.println("DIAGNOSTICS: no instrument for " + query);
                return;
            }
            var instrument = found.get(0);
            var listings = overview.listings(instrument);
            System.out.println("DIAGNOSTICS: " + instrument.name() + " " + instrument.wkn() + " listings "
                    + listings.stream().map(listing -> listing.exchangeId() + "/" + listing.venue() + "/" + listing.id().value()).toList());
            for (String exchange : exchanges) {
                var listing = listings.stream().filter(candidate -> exchange.isBlank()
                        || candidate.exchangeId().equalsIgnoreCase(exchange)
                        || candidate.venue().toLowerCase(java.util.Locale.ROOT).contains(exchange.toLowerCase(java.util.Locale.ROOT))).findFirst();
                if (listing.isEmpty()) {
                    System.out.println("DIAGNOSTICS: no listing of " + instrument.name() + " on " + exchange);
                    continue;
                }
                Platform.runLater(() -> fxPerspectives.execute(new WorkspaceCommand.OpenInstrumentPanel(
                                com.aresstack.aitrader.application.workspace.PanelKind.CHART, instrument, listing.get(), instrument.id()))
                        .thenAccept(result -> Platform.runLater(() -> fxPerspectives.execute(new WorkspaceCommand.ConfigureChart(
                                result.reference(), null, com.aresstack.aitrader.domain.ChartRange.TODAY,
                                com.aresstack.aitrader.domain.AggregationPeriod.ONE_MINUTE, null, null, null, null)))));
            }
        } catch (RuntimeException failure) {
            failure.printStackTrace();
        }
    }

    /** Shows every perspective with all of its windows, opens the order tool, then exits with a verdict. */
    private void smokeTest(Stage stage) {
        try {
            // A window that cannot be built is an error the user would read; the others come all the same.
            var broken = new java.util.concurrent.ConcurrentLinkedQueue<String>();
            var told = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> {
                broken.add(thread.getName() + ": " + failure);
                told.uncaughtException(thread, failure);
            });
            // A stored set may predate newer templates; only the perspective added here is counted.
            int before = perspectives.ids().size();
            java.util.concurrent.CompletableFuture<?> shown = java.util.concurrent.CompletableFuture.completedFuture(null);
            for (String id : perspectives.ids()) {
                shown = shown.thenCompose(ignored -> fxPerspectives.execute(new WorkspaceCommand.ActivatePerspective(id)))
                        .thenRunAsync(() -> host.active().complete(), Platform::runLater);
            }
            shown.thenCompose(ignored -> fxPerspectives.execute(new WorkspaceCommand.ActivatePerspective("trading")))
                    .thenCompose(ignored -> fxPerspectives.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true)))
                    .thenCompose(ignored -> fxPerspectives.execute(new WorkspaceCommand.CreatePerspective("Smoke", "analysis")))
                    .whenComplete((result, failure) -> Platform.runLater(() -> {
                        host.active().complete();
                        host.applyCss();
                        host.layout();
                        var state = fxPerspectives.active().state();
                        var failed = new java.util.ArrayList<String>();
                        if (failure != null) failed.add("command failed: " + failure);
                        else if (!result.ok()) failed.add("command refused: " + result.message());
                        if (!broken.isEmpty()) failed.add("errors: " + broken);
                        if (!stage.isShowing()) failed.add("stage not showing");
                        if (stage.getIcons().isEmpty()) failed.add("main window without the program icon");
                        if (!"Smoke".equals(state.name())) failed.add("active perspective is " + state.name());
                        int open = host.active().panels().openPanelCount();
                        if (open != 2) failed.add("open central panels: " + open + " instead of the chart and the page about the share");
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
