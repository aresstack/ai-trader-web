package demo.ui.fx.shell;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.window.DockWidget;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the user does to a centre window (own window, maximize) and what the workspace reports
 * back travel on two threads. An older report that arrives after the user's click must not undo
 * the click: that once started an endless undock and redock which left the application dead.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PanelHostWindowStateTest {
    @TempDir Path home;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<WorkspaceEvent> events = new CopyOnWriteArrayList<>();
    private Perspectives perspectives;
    private WorkspaceCommandBus bus;
    private ConnectionController connection;
    private PanelRegistry registry;
    private PanelHost host;
    private Stage stage;
    private String panelId;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null, null, List::of);
        perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        ListingPreference first = ListingPreference.first();
        bus = new WorkspaceCommandBus(perspectives, overview, first, null, null, worker);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        fx(() -> {
            connection = new ConnectionController(broker);
            DesktopContext context = new DesktopContext(overview, null, null, null, null, connection, first, worker);
            FxWorkspace workspace = new FxWorkspace(perspectives.active(), bus);
            registry = new PanelRegistry(workspace, new PanelFactory(context));
            host = new PanelHost(workspace, registry);
            stage = new Stage();
            stage.setScene(new Scene(host, 1000, 700));
            stage.show();
            return null;
        });
        panelId = bus.execute(WorkspaceCommand.OpenPanel.fresh(PanelKind.EXCHANGES)).get(5, TimeUnit.SECONDS).reference();
        bus.execute(new WorkspaceCommand.MovePanel(panelId, new PanelBounds(60, 40, 420, 300))).get(5, TimeUnit.SECONDS);
        await(() -> host.widget(panelId) != null);
        settle();
        perspectives.active().observe(events::add);
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            if (host != null) host.closeAll();
            if (registry != null) registry.close();
            if (stage != null) stage.close();
            if (connection != null) connection.close();
            return null;
        });
        perspectives.close();
        worker.shutdownNow();
    }

    @Test void anOlderReportDoesNotUndoTheOwnWindow() throws Exception {
        DockWidget widget = fx(() -> host.widget(panelId));
        fx(() -> {
            // A change of the same window that is still on its way when the user clicks ...
            bus.execute(new WorkspaceCommand.MovePanel(panelId, new PanelBounds(70, 50, 420, 300)));
            // ... the click on "own window" ...
            widget.undockNow();
            // ... and both are through the workspace before the interface hears of either.
            Thread.sleep(300);
            return null;
        });
        Thread.sleep(1500);
        settle();
        assertTrue(fx(widget::isUndocked), "the window the user took out stays out");
        assertTrue(perspectives.active().state().panel(panelId).orElseThrow().undocked());
        assertEquals(1, events.stream().filter(WorkspaceEvent.PanelDockingChanged.class::isInstance).count(),
                "one click is one change, not a chain of undocking and redocking");
    }

    @Test void anOlderReportDoesNotUndoMaximize() throws Exception {
        DockWidget widget = fx(() -> host.widget(panelId));
        fx(() -> {
            bus.execute(new WorkspaceCommand.MovePanel(panelId, new PanelBounds(70, 50, 420, 300)));
            widget.setMaximized(true);
            Thread.sleep(300);
            return null;
        });
        Thread.sleep(1500);
        settle();
        assertTrue(fx(widget::isMaximized), "the maximized window stays maximized");
        assertTrue(perspectives.active().state().panel(panelId).orElseThrow().maximized());
        assertEquals(2, events.stream().filter(WorkspaceEvent.PanelMoved.class::isInstance).count(),
                "the move and the maximize, nothing bouncing back and forth");
    }

    @Test void theWorkspaceStillMovesAWindowIntoItsOwnStageAndBack() throws Exception {
        DockWidget widget = fx(() -> host.widget(panelId));
        bus.execute(new WorkspaceCommand.UndockPanel(panelId, true)).get(5, TimeUnit.SECONDS);
        await(() -> fx(widget::isUndocked));
        bus.execute(new WorkspaceCommand.UndockPanel(panelId, false)).get(5, TimeUnit.SECONDS);
        await(() -> !fx(widget::isUndocked));
        bus.execute(new WorkspaceCommand.MaximizePanel(panelId, true)).get(5, TimeUnit.SECONDS);
        await(() -> fx(widget::isMaximized));
        settle();
        assertFalse(fx(widget::isUndocked));
        assertEquals(2, events.stream().filter(WorkspaceEvent.PanelDockingChanged.class::isInstance).count());
    }

    @Test void aStoredPlaceOutsideThePaneComesBackIntoView() throws Exception {
        DockWidget widget = fx(() -> host.widget(panelId));
        bus.execute(new WorkspaceCommand.MovePanel(panelId, new PanelBounds(3000, 2000, 420, 300))).get(5, TimeUnit.SECONDS);
        settle();
        assertTrue(fx(() -> inView(widget)), "a place outside the pane is not taken as it is: " + fx(widget::geometry));
    }

    @Test void theTaskBarBringsALostWindowBack() throws Exception {
        DockWidget widget = fx(() -> host.widget(panelId));
        fx(() -> {
            widget.setLayoutX(-900);
            widget.setLayoutY(-500);
            return null;
        });
        bus.execute(new WorkspaceCommand.FocusPanel(panelId)).get(5, TimeUnit.SECONDS);
        settle();
        assertTrue(fx(() -> inView(widget)), "focusing a window from the task bar shows it: " + fx(widget::geometry));
    }

    @Test void aSmallerMainWindowTakesItsWindowsAlong() throws Exception {
        DockWidget widget = fx(() -> host.widget(panelId));
        bus.execute(new WorkspaceCommand.MovePanel(panelId, new PanelBounds(560, 380, 420, 300))).get(5, TimeUnit.SECONDS);
        settle();
        fx(() -> {
            host.resize(400, 300);
            return null;
        });
        settle();
        assertTrue(fx(() -> inView(widget)), "the window follows the shrinking pane: " + fx(widget::geometry));
    }

    /** The title bar lies within the pane's height and at least a grip of it within its width. */
    private boolean inView(DockWidget widget) {
        double left = Math.max(0, widget.getLayoutX());
        double right = Math.min(host.getWidth(), widget.getLayoutX() + widget.getWidth());
        return right - left >= 100 && widget.getLayoutY() >= 0 && widget.getLayoutY() + 20 <= host.getHeight()
                && widget.getWidth() >= 180 && widget.getHeight() >= 120;
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("Condition not met within timeout.");
            Thread.sleep(40);
        }
    }

    private static void settle() throws Exception {
        for (int pass = 0; pass < 3; pass++) {
            Thread.sleep(100);
            fx(() -> null);
        }
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
