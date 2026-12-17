package demo.ui.fx;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Workspace;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.assistant.AssistantPane;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.explorer.MarketExplorer;
import demo.ui.fx.header.FxStatusBar;
import demo.ui.fx.panel.OrderPanel;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.shell.WorkspaceShell;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The status bar with the connection indicator must stay visible below the shell. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class StatusBarVisibilityTest {
    @TempDir Path home;

    @Test void statusBarStaysInsideTheSceneWithAllColumnsOpen() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        ExecutorService worker = Executors.newCachedThreadPool();
        Stage[] stage = new Stage[1];
        WorkspaceShell[] shell = new WorkspaceShell[1];
        FxWorkspace[] workspace = new FxWorkspace[1];
        FxStatusBar[] status = new FxStatusBar[1];
        try {
            onFx(() -> {
                BrokerSessionPort broker = new BrokerSessionPort() {
                    @Override public void connect() { }
                    @Override public boolean isConnected() { return false; }
                    @Override public void close() { }
                };
                AccountDataPort accounts = new AccountDataPort() {
                    @Override public List<AccountId> accounts() { return List.of(); }
                    @Override public com.aresstack.aitrader.domain.AccountPortfolio portfolio(AccountId account) { return null; }
                    @Override public List<com.aresstack.aitrader.domain.AccountCash> cash(AccountId account) { return List.of(); }
                };
                MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null,
                        value -> null, List::of);
                ConnectionController connection = new ConnectionController(broker);
                Watchlists watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
                Workspace core = new Workspace(WorkspaceState.empty("analysis", "Analyse"));
                workspace[0] = new FxWorkspace(core, new WorkspaceCommandBus(core, overview, ListingPreference.first(),
                        watchlists, null, worker));
                AccountOverviewController accountOverview = new AccountOverviewController(accounts, connection);
                DesktopContext context = new DesktopContext(workspace[0], overview, new LiveNews(List::of),
                        new ReadNewsArticle(id -> ""), watchlists, accountOverview, connection,
                        ListingPreference.first(), worker);
                shell[0] = new WorkspaceShell(workspace[0], new MarketExplorer(context), new PanelFactory(context),
                        new AssistantPane(workspace[0]), new OrderPanel(context));
                status[0] = new FxStatusBar(connection, accountOverview);
                BorderPane root = new BorderPane(shell[0]);
                root.setBottom(status[0]);
                stage[0] = new Stage();
                Scene scene = new Scene(root, 1400, 700);
                Theme.LIGHT.apply(scene);
                stage[0].setScene(scene);
                stage[0].show();
                return null;
            });
            workspace[0].execute(new WorkspaceCommand.ApplyConfiguration(WorkspaceConfiguration.defaults().get(0))).get(5, TimeUnit.SECONDS);
            workspace[0].execute(new WorkspaceCommand.ShowOrderPanel(true)).get(5, TimeUnit.SECONDS);
            Thread.sleep(500);
            String report = onFx(() -> {
                shell[0].getScene().getRoot().applyCss();
                shell[0].getScene().getRoot().layout();
                Bounds bounds = status[0].localToScene(status[0].getBoundsInLocal());
                return bounds.getMaxY() + "/" + shell[0].getScene().getHeight() + " minHeight=" + shell[0].minHeight(-1)
                        + " indicator=" + (status[0].lookup(".connection-indicator") != null || status[0].getChildren().size() > 4);
            });
            System.out.println("STATUS " + report);
            double maxY = Double.parseDouble(report.split("/")[0]);
            assertTrue(maxY <= 700.5, "status bar pushed out of the scene: " + report);
        } finally {
            onFx(() -> {
                if (shell[0] != null) shell[0].closeAll();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            worker.shutdownNow();
            Platform.exit();
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
