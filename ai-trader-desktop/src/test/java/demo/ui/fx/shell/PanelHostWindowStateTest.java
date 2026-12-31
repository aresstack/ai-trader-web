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
        panelId = bus.execute(WorkspaceCommand.OpenPanel.fresh(PanelKind.EXCHANGES)).get(60, TimeUnit.SECONDS).reference();
        bus.execute(new WorkspaceCommand.MovePanel(panelId, new PanelBounds(60, 40, 420, 300))).get(60, TimeUnit.SECONDS);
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
        bus.execute(new WorkspaceCommand.UndockPanel(panelId, true)).get(60, TimeUnit.SECONDS);
        await(() -> fx(widget::isUndocked));
        bus.execute(new WorkspaceCommand.UndockPanel(panelId, false)).get(60, TimeUnit.SECONDS);
        await(() -> !fx(widget::isUndocked));
        bus.execute(new WorkspaceCommand.MaximizePanel(panelId, true)).get(60, TimeUnit.SECONDS);
        await(() -> fx(widget::isMaximized));
        settle();
        assertFalse(fx(widget::isUndocked));
        assertEquals(2, events.stream().filter(WorkspaceEvent.PanelDockingChanged.class::isInstance).count());
    }

    @Test void aStoredPlaceOutsideThePaneComesBackIntoView() throws Exception {
        DockWidget widget = fx(() -> host.widget(panelId));
        bus.execute(new WorkspaceCommand.MovePanel(panelId, new PanelBounds(3000, 2000, 420, 300))).get(60, TimeUnit.SECONDS);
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
        bus.execute(new WorkspaceCommand.FocusPanel(panelId)).get(60, TimeUnit.SECONDS);
        settle();
        assertTrue(fx(() -> inView(widget)), "focusing a window from the task bar shows it: " + fx(widget::geometry));
    }

    @Test void aSmallerMainWindowTakesItsWindowsAlong() throws Exception {
        DockWidget widget = fx(() -> host.widget(panelId));
        bus.execute(new WorkspaceCommand.MovePanel(panelId, new PanelBounds(560, 380, 420, 300))).get(60, TimeUnit.SECONDS);
        settle();
        fx(() -> {
            host.resize(400, 300);
            return null;
        });
        settle();
        assertTrue(fx(() -> inView(widget)), "the window follows the shrinking pane: " + fx(widget::geometry));
    }

    private String open(PanelKind kind) throws Exception {
        String id = bus.execute(WorkspaceCommand.OpenPanel.fresh(kind)).get(60, TimeUnit.SECONDS).reference();
        await(() -> host.widget(id) != null);
        return id;
    }

    /** Where the windows stand on screen, after checking that all are seen whole and none lies on another. */
    private java.util.Map<String, DockWidget.Geometry> inOrder(List<String> ids) throws Exception {
        settle();
        return fx(() -> {
            java.util.Map<String, DockWidget.Geometry> places = new java.util.LinkedHashMap<>();
            for (String id : ids) {
                DockWidget widget = host.widget(id);
                DockWidget.Geometry place = widget.geometry();
                assertTrue(widget.isVisible(), id + " is shown");
                assertTrue(place.x() >= 0 && place.y() >= 0 && place.x() + place.width() <= host.getWidth()
                        && place.y() + place.height() <= host.getHeight(), id + " stands inside the pane: " + place);
                places.forEach((other, there) -> assertFalse(
                        Math.min(there.x() + there.width(), place.x() + place.width()) - Math.max(there.x(), place.x()) > 1
                                && Math.min(there.y() + there.height(), place.y() + place.height()) - Math.max(there.y(), place.y()) > 1,
                        id + " " + place + " lies on " + other + " " + there));
                places.put(id, place);
            }
            return places;
        });
    }

    @Test void newWindowsStandBesideEachOtherAndFollowTheArea() throws Exception {
        List<String> ids = new java.util.ArrayList<>(List.of(panelId));
        for (PanelKind kind : List.of(PanelKind.QUOTE, PanelKind.DEPTH, PanelKind.TIME_AND_SALES)) ids.add(open(kind));
        var before = inOrder(ids);
        fx(() -> {
            host.resize(820, 600);
            return null;
        });
        inOrder(ids);
        fx(() -> {
            host.resize(1000, 700);
            return null;
        });
        assertEquals(before, inOrder(ids), "back at its old size, the pane looks as before");
        PanelBounds stored = perspectives.active().state().panel(ids.get(1)).orElseThrow().bounds();
        assertTrue(stored.shared(), "a place chosen for the user is a share of the area: " + stored);
    }

    @Test void aClosedNeighbourLeavesNoHole() throws Exception {
        for (var panel : perspectives.active().state().panels()) {
            if (perspectives.active().state().inCenter(panel.panelId())) {
                bus.execute(new WorkspaceCommand.ClosePanel(panel.panelId())).get(60, TimeUnit.SECONDS);
            }
        }
        String first = open(PanelKind.EXCHANGES), second = open(PanelKind.EXCHANGES);
        var both = inOrder(List.of(first, second));
        assertTrue(both.get(first).width() < 1000 || both.get(first).height() < 700, "the first made room: " + both);
        bus.execute(new WorkspaceCommand.ClosePanel(second)).get(60, TimeUnit.SECONDS);
        assertEquals(new DockWidget.Geometry(0, 0, 1000, 700), inOrder(List.of(first)).get(first));
    }

    @Test void afterAStartTheWindowsLieOverEachOtherAsTheyWereLeft() throws Exception {
        open(PanelKind.QUOTE);
        open(PanelKind.DEPTH);
        bus.execute(new WorkspaceCommand.MaximizePanel(panelId, true)).get(60, TimeUnit.SECONDS);
        settle();
        List<PanelKind> left = fx(() -> stacked(host, perspectives));
        assertEquals(List.of(PanelKind.QUOTE, PanelKind.DEPTH, PanelKind.EXCHANGES), left.subList(left.size() - 3, left.size()));
        perspectives.saveNow();

        Perspectives next = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        next.load();
        try {
            fx(() -> {
                MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null, null, List::of);
                ListingPreference first = ListingPreference.first();
                DesktopContext context = new DesktopContext(overview, null, null, null, null, connection, first, worker);
                FxWorkspace workspace = new FxWorkspace(next.active(), new WorkspaceCommandBus(next, overview, first, null, null, worker));
                PanelRegistry panels = new PanelRegistry(workspace, new PanelFactory(context));
                PanelHost started = new PanelHost(workspace, panels);
                try {
                    assertEquals(left, stacked(started, next), "the maximized window covers the others again");
                } finally {
                    started.closeAll();
                    panels.close();
                }
                return null;
            });
        } finally {
            next.close();
        }
    }

    /** The windows as they lie over each other, the one in front last. */
    private static List<PanelKind> stacked(PanelHost host, Perspectives of) {
        return of.active().state().panels().stream().filter(panel -> host.widget(panel.panelId()) != null)
                .sorted(java.util.Comparator.comparingInt(panel -> host.getChildren().indexOf(host.widget(panel.panelId()))))
                .map(com.aresstack.aitrader.application.workspace.PanelState::kind).toList();
    }

    @Test void aClickOnTheTitleBarIsNoMove() throws Exception {
        String id = open(PanelKind.QUOTE);
        settle();
        fx(() -> {
            javafx.scene.Node bar = host.widget(id).lookup(".panel-header");
            javafx.geometry.Point2D at = bar.localToScene(60, 10);
            for (var type : List.of(javafx.scene.input.MouseEvent.MOUSE_PRESSED, javafx.scene.input.MouseEvent.MOUSE_RELEASED)) {
                bar.fireEvent(new javafx.scene.input.MouseEvent(type, at.getX(), at.getY(), at.getX(), at.getY(),
                        javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false,
                        type == javafx.scene.input.MouseEvent.MOUSE_PRESSED, false, false, true, false, true, null));
            }
            return null;
        });
        settle();
        assertTrue(perspectives.active().state().panel(id).orElseThrow().bounds().shared(), "the place still follows the others");
    }

    @Test void contentThatIsTooWideIsCutAtTheFrame() throws Exception {
        boolean clipped = fx(() -> {
            javafx.scene.Node content = registry.existing(panelId).orElseThrow().node();
            javafx.scene.Node frame = content.getParent();
            return frame.getClip() != null && frame.getClip().getLayoutBounds().getWidth() <= host.widget(panelId).getWidth()
                    && content.getLayoutX() == 0;
        });
        assertTrue(clipped);
    }

    /** The title bar lies within the pane's height and at least a grip of it within its width. */
    private boolean inView(DockWidget widget) {
        double left = Math.max(0, widget.getLayoutX());
        double right = Math.min(host.getWidth(), widget.getLayoutX() + widget.getWidth());
        return right - left >= 100 && widget.getLayoutY() >= 0 && widget.getLayoutY() + 20 <= host.getHeight()
                && widget.getWidth() >= 180 && widget.getHeight() >= 120;
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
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
        return task.get(60, TimeUnit.SECONDS);
    }
}
