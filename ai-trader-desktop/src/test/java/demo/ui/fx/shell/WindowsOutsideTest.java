package demo.ui.fx.shell;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WindowPlace;
import com.aresstack.aitrader.application.workspace.WindowPlacement;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.window.DockWidget;
import javafx.scene.Node;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** Windows beside the main window, as on a second screen: they stay whatever perspective is shown, and are there again after a restart. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WindowsOutsideTest {
    private static final WindowPlacement PLACE = new WindowPlacement(120, 90, 640, 420, false);
    @TempDir Path home;
    private DemoDesk desk;

    /** The windows of the system beside the main window, by their titles. */
    private List<Stage> stages() throws Exception {
        return onFx(() -> Window.getWindows().stream().filter(window -> window instanceof Stage && window != desk.stage() && window.isShowing()).map(Stage.class::cast).toList());
    }

    private Stage only() throws Exception {
        List<Stage> stages = stages();
        assertEquals(1, stages.size(), () -> "windows beside the main window: " + stages.stream().map(Stage::getTitle).toList());
        return stages.getFirst();
    }

    private static List<Double> place(Stage stage) throws Exception {
        return onFx(() -> List.of(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight()));
    }

    private String analystsOutside(String security) throws Exception {
        String company = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.COMPANY, desk.instrument(security), null));
        desk.run(new WorkspaceCommand.LinkPanel(company, WorkspaceState.FOCUS_GROUP, true));
        String analysts = desk.run(new WorkspaceCommand.TakeOutTab(company, "ANALYSTS", new WindowPlace.Outside(PLACE)));
        await("the window comes up", () -> !stages().isEmpty());
        return analysts;
    }

    private PanelState panel(String id) throws Exception {
        return onFx(() -> desk.perspectives().tabs().stream().map(tab -> desk.perspectives().workspace(tab.id()).state()).flatMap(state -> state.panel(id).stream()).findFirst().orElse(null));
    }

    private void pick(String security) throws Exception {
        Instrument share = desk.instrument(security);
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, share));
    }

    @Test void itStaysWithEveryPerspectiveAndIsThereAgainAfterARestart() throws Exception {
        desk = DemoDesk.open(home, "2026-03-02T15:00:00Z");
        try {
            String analysts = analystsOutside("DEMO-ARVX");
            Stage outside = only();
            assertEquals(List.of(120.0, 90.0, 640.0, 420.0), place(outside));
            assertTrue(onFx(outside::getTitle).endsWith("Analysten"), outside.getTitle());
            onFx(() -> {
                outside.setX(300);
                return null;
            });
            await("the place is noted", () -> new WindowPlacement(300, 90, 640, 420, false).equals(panel(analysts).outside()));

            desk.run(new WorkspaceCommand.ActivatePerspective("market"));
            assertTrue(onFx(outside::isShowing));
            pick("DEMO-QNDL");
            String name = desk.instrument("DEMO-QNDL").name();
            await("it goes along with the windows shown", () -> onFx(outside::getTitle).contains(name));
            // The user works in it, and nothing complains that this perspective has no such window.
            List<String> complaints = new java.util.concurrent.CopyOnWriteArrayList<>();
            onFx(() -> {
                desk.perspectives().setOnFailure(complaints::add);
                Node root = outside.getScene().getRoot();
                javafx.event.Event.fireEvent(root, new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_PRESSED, 200, 200, 500, 300,
                        javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, false, false, true, null));
                outside.setY(60);
                return null;
            });
            await("the place is noted", () -> panel(analysts).outside().y() == 60);
            assertEquals(List.of(), complaints);
        } finally {
            desk.close();
        }
        assertEquals(List.of(), stages(), "no window outlives the program");

        desk = DemoDesk.open(home, "2026-03-03T15:00:00Z");
        try {
            assertEquals("market", onFx(() -> desk.perspectives().activeId()));
            await("the window is there again", () -> !stages().isEmpty());
            Stage outside = only();
            assertEquals(List.of(300.0, 60.0, 640.0, 420.0), place(outside));
            assertTrue(onFx(outside::getTitle).endsWith("Analysten"), outside.getTitle());
            String name = desk.instrument("DEMO-QNDL").name();
            await("it shows what it showed", () -> onFx(outside::getTitle).contains(name));

            // Its own perspective finds the window that is there already.
            desk.run(new WorkspaceCommand.ActivatePerspective(DemoDesk.DESK));
            assertSame(outside, only());
        } finally {
            desk.close();
        }
    }

    @Test void itComesIntoTheMainWindowOrGoesForGood() throws Exception {
        desk = DemoDesk.open(home, "2026-03-02T15:00:00Z");
        try {
            String analysts = analystsOutside("DEMO-ARVX");
            Stage outside = only();
            onFx(() -> {
                ((javafx.scene.control.Button) outside.getScene().getRoot().lookup(".win-close")).fire();
                return null;
            });
            await("it comes in", () -> !panel(analysts).undocked() && panel(analysts).bounds() != null && stages().isEmpty());
            DockWidget widget = onFx(() -> desk.frame(analysts));
            await("and is there to be seen", () -> onFx(() -> widget.isVisible() && widget.getWidth() > 200 && widget.getHeight() > 120));
            // Out once more it goes to its place on the screen.
            desk.run(new WorkspaceCommand.UndockPanel(analysts, true));
            await("out again", () -> !stages().isEmpty());
            assertEquals(List.of(120.0, 90.0, 640.0, 420.0), place(only()));

            // Its only tab goes back into the window it came from, and nothing is left of it.
            String company = onFx(() -> desk.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.COMPANY && !panel.panelId().equals(analysts)
                    && panel.tabNames().size() == 5).map(PanelState::panelId).findFirst().orElseThrow());
            desk.run(new WorkspaceCommand.MoveTab(analysts, "ANALYSTS", company));
            await("the empty window closes", () -> stages().isEmpty());
            assertNull(onFx(widget::getParent), "nor does it stay in the main window");
            desk.run(new WorkspaceCommand.Undo());
            await("and is back", () -> !stages().isEmpty());
            assertEquals(List.of(120.0, 90.0, 640.0, 420.0), place(only()));
        } finally {
            desk.close();
        }
    }
}
