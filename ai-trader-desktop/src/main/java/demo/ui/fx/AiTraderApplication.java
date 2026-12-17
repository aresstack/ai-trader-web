package demo.ui.fx;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.workspace.ConnectionActions;
import com.aresstack.aitrader.application.workspace.ConnectionState;
import com.aresstack.aitrader.application.workspace.ExplorerMode;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Workspace;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.assistant.AssistantPane;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.explorer.MarketExplorer;
import demo.ui.fx.panel.OrderPanel;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.shell.WorkspaceShell;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import demo.ui.fx.workspace.WorkspaceLibrary;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Composition root: broker adapters, core workspace, JavaFX projection and the main window. */
public final class AiTraderApplication extends Application {
    private ConnectionController connection;
    private AccountOverviewController accountOverview;
    private FxWorkspace workspace;
    private WorkspaceShell shell;
    private ExecutorService worker;

    @Override public void stop() {
        if (shell != null) shell.closeAll();
        if (workspace != null) workspace.close();
        if (accountOverview != null) accountOverview.close();
        if (connection != null) connection.close();
        if (worker != null) worker.shutdownNow();
    }

    @Override public void start(Stage stage) {
        var settings = new com.aresstack.aitrader.adapter.keepass.BrokerLoginSettings();
        var vault = new com.aresstack.aitrader.adapter.keepass.KeePassLoginVault(
                Path.of(System.getProperty("user.home"), ".ai-trader", "keepass"),
                settings, new demo.ui.fx.connection.FxKeePassPairingCallback(stage));
        var locatorSettings = new com.aresstack.aitrader.adapter.comdirect.LoginLocatorSettings();
        var settingsDialog = new demo.ui.fx.connection.LoginSettingsDialog(settings, vault, locatorSettings);
        var broker = new com.aresstack.aitrader.adapter.comdirect.ComdirectConnection(vault, locatorSettings, settings::headless);
        connection = new ConnectionController(broker);
        accountOverview = new AccountOverviewController(broker.accountDataPort(), connection);
        var overview = new MarketOverview(broker.instrumentSearchPort(), broker.listingPort(),
                broker.historicalDataPort(), broker.marketDataPort(), broker.newsPort());
        var liveNews = new LiveNews(broker.newsPort());
        var articles = new ReadNewsArticle(broker.newsArticlePort());
        worker = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "desktop-worker");
            thread.setDaemon(true);
            return thread;
        });
        Path home = dataDirectory();
        var watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
        ListingPreference preference = listings ->
                SelectionDefaults.listing(listings, SelectionDefaults.preferredExchange());
        var core = new Workspace(WorkspaceState.empty("analysis", "Analyse"));
        var bus = new WorkspaceCommandBus(core, overview, preference, watchlists, connectionActions());
        connection.stateProperty().addListener((observable, oldValue, state) -> bus.connectionChanged(map(state)));
        workspace = new FxWorkspace(core, bus);
        var context = new DesktopContext(workspace, overview, liveNews, articles, watchlists, accountOverview,
                connection, preference, worker);
        var library = new WorkspaceLibrary(workspace, new JsonWorkspaceStore(home.resolve("workspaces.json")), worker);
        List<WorkspaceConfiguration> configurations = library.load();
        var explorer = new MarketExplorer(context);
        shell = new WorkspaceShell(workspace, explorer, new PanelFactory(context), new AssistantPane(workspace),
                new OrderPanel(context));
        var window = new MainWindow(context, shell, library, () -> settingsDialog.show(stage), explorer::search);
        window.show(stage);
        library.switchTo(configurations.get(0).id());
        handleArguments(stage, broker, bus);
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
            case CONNECTING -> ConnectionState.CONNECTING;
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

    private void handleArguments(Stage stage, com.aresstack.aitrader.adapter.comdirect.ComdirectConnection broker,
                                 WorkspaceCommandBus bus) {
        List<String> arguments = getParameters().getRaw();
        if (arguments.contains("--inspect-account-schema")) {
            connection.stateProperty().addListener((observable, oldState, newState) -> {
                if (newState == ConnectionController.State.CONNECTED) {
                    workspace.execute(new WorkspaceCommand.SetExplorerMode(ExplorerMode.PORTFOLIO));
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

    /** Open every built-in workspace and the order ticket, then exit with a verdict on stdout. */
    private void smokeTest(Stage stage) {
        try {
            workspace.execute(new WorkspaceCommand.ApplyConfiguration(WorkspaceConfiguration.defaults().get(1)))
                    .thenCompose(ignored -> workspace.execute(new WorkspaceCommand.ShowOrderPanel(true)))
                    .thenCompose(ignored -> workspace.execute(new WorkspaceCommand.ShowAssistant(true)))
                    .whenComplete((result, failure) -> Platform.runLater(() -> {
                        shell.applyCss();
                        shell.layout();
                        var state = workspace.state();
                        boolean ok = failure == null && stage.isShowing() && shell.panels().openPanelCount() == 2
                                && state.orderPanelVisible() && state.assistantVisible() && state.explorerVisible();
                        System.out.println(ok ? "JAVA_FX_SMOKE_OK: workspace shell, explorer, chart, quote, order ticket, assistant"
                                : "JAVA_FX_SMOKE_FAILED: panels=" + shell.panels().openPanelCount() + " state=" + state);
                        shell.closeAll();
                        stage.close();
                        Platform.exit();
                        if (!ok) System.exit(1);
                    }));
        } catch (RuntimeException failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}
