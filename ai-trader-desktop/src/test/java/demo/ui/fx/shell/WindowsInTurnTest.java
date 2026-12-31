package demo.ui.fx.shell;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.PanelFactory;
import demo.ui.fx.window.DockWidget;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A perspective that is shown for the first time stands at once, and its windows are built one after another. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WindowsInTurnTest {
    @TempDir Path home;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Perspectives perspectives;
    private WorkspaceCommandBus bus;
    private ConnectionController connection;
    private PanelRegistry registry;
    private PanelHost host;
    private final StackPane desk = new StackPane();
    private Stage stage;
    private DesktopContext context;
    private String large, small, parked;
    /** The windows in the order they were built. */
    private final Set<String> turns = new LinkedHashSet<>();

    @BeforeEach void aPerspectiveWithThreeWindows() throws Exception {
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
        for (PanelState panel : perspectives.active().state().panels()) {
            if (perspectives.active().state().inCenter(panel.panelId())) run(new WorkspaceCommand.ClosePanel(panel.panelId()));
        }
        parked = window(PanelKind.QUOTE, new PanelBounds(0, 0, 900, 300));
        small = window(PanelKind.EXCHANGES, new PanelBounds(0, 0, 400, 700));
        large = window(PanelKind.DEPTH, new PanelBounds(400, 0, 600, 700));
        run(new WorkspaceCommand.MinimizePanel(parked, true));
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        fx(() -> {
            connection = new ConnectionController(broker);
            stage = new Stage();
            stage.setScene(new Scene(desk, 1000, 700));
            stage.show();
            return null;
        });
        context = new DesktopContext(overview, null, null, null, null, connection, first, worker);
    }

    private String window(PanelKind kind, PanelBounds bounds) throws Exception {
        String id = run(WorkspaceCommand.OpenPanel.fresh(kind)).reference();
        run(new WorkspaceCommand.MovePanel(id, bounds));
        return id;
    }

    private CommandResult run(WorkspaceCommand command) throws Exception {
        return bus.execute(command).get(60, TimeUnit.SECONDS);
    }

    /** What happens when the user turns to the perspective. */
    private void build() {
        FxWorkspace workspace = new FxWorkspace(perspectives.active(), bus);
        registry = new PanelRegistry(workspace, new PanelFactory(context));
        host = new PanelHost(workspace, registry);
        host.getChildren().addListener((ListChangeListener<Node>) change -> {
            while (change.next()) for (Node added : change.getAddedSubList()) if (added instanceof DockWidget widget) turns.add(id(widget));
        });
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            if (host != null) host.closeAll();
            if (registry != null) registry.close();
            stage.close();
            connection.close();
            return null;
        });
        perspectives.close();
        worker.shutdownNow();
    }

    @Test void thePlacesStandAtOnceAndFillOneAfterAnother() throws Exception {
        fx(() -> {
            build();
            desk.getChildren().setAll(host);
            desk.applyCss();
            desk.layout();
            assertEquals(List.of(), built(), "no window has been built yet");
            assertEquals(3, host.openPanelCount(), "but all of them count");
            assertEquals(List.of(parked, small, large), host.taskbarWindows().stream().map(PanelHost.TaskbarWindow::panelId).toList());
            assertEquals(List.of(parked), host.minimizedWindows().stream().map(PanelHost.MinimizedWindow::panelId).toList());
            List<ComingWindow> places = places();
            assertEquals(2, places.stream().filter(ComingWindow::isVisible).count(), "the parked one has no place on the desk");
            assertTrue(places.stream().anyMatch(place -> place.isVisible() && place.getLayoutX() == 400 && place.getWidth() == 600), "at its own place");
            return null;
        });
        await(() -> fx(() -> places().isEmpty()));
        fx(() -> {
            assertEquals(List.of(large, small, parked), List.copyOf(turns), "what the user sees most of comes first");
            assertEquals(new DockWidget.Geometry(400, 0, 600, 700), host.widget(large).geometry());
            assertEquals(new DockWidget.Geometry(0, 0, 400, 700), host.widget(small).geometry());
            assertEquals(List.of(parked, small, large), host.taskbarWindows().stream().map(PanelHost.TaskbarWindow::panelId).toList(),
                    "in the task bar they stand as they were opened");
            return null;
        });
    }

    @Test void whoAsksForAWindowGetsItAtOnce() throws Exception {
        fx(() -> {
            build();
            desk.getChildren().setAll(host);
            assertNotNull(host.widget(small));
            assertEquals(List.of(small), built(), "only this one");
            assertTrue(registry.existing(parked).isPresent(), "also the panel of a window nobody sees");
            return null;
        });
        await(() -> fx(() -> places().isEmpty()));
        assertEquals(2, fx(() -> built().size()), "the parked one lives in the status bar");
    }

    @Test void aWindowThatWasClosedInTheMeantimeNeverComes() throws Exception {
        fx(() -> {
            build();
            return null;
        });
        run(new WorkspaceCommand.ClosePanel(large));
        fx(() -> desk.getChildren().setAll(host));
        await(() -> fx(() -> places().isEmpty()));
        assertEquals(List.of(small), fx(this::built));
        assertEquals(2, fx(() -> host.openPanelCount()));
    }

    @Test void inTheBackgroundNothingIsBuilt() throws Exception {
        fx(() -> {
            build();
            return null;
        });
        Thread.sleep(300);
        assertEquals(List.of(), fx(this::built));
        fx(() -> desk.getChildren().setAll(host));
        await(() -> fx(() -> places().isEmpty()));
        assertEquals(Set.of(small, large), Set.copyOf(fx(this::built)));
    }

    private List<ComingWindow> places() {
        return host.getChildren().stream().filter(ComingWindow.class::isInstance).map(ComingWindow.class::cast).toList();
    }

    /** The windows on the desk, by their panels; asking the host for them would build them. */
    private List<String> built() {
        return host.getChildren().stream().filter(DockWidget.class::isInstance).map(DockWidget.class::cast).map(this::id).toList();
    }

    private String id(DockWidget widget) {
        return perspectives.active().state().panels().stream().map(PanelState::panelId)
                .filter(id -> !registry.queue().contains(id) && host.widget(id) == widget).findFirst().orElseThrow();
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("Condition not met within timeout.");
            Thread.sleep(30);
        }
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        if (Platform.isFxApplicationThread()) return work.call();
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        try {
            return task.get(60, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }
}
