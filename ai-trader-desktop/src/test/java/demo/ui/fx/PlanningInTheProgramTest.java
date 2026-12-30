package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import demo.ui.fx.present.Stagehand;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The perspective for the next trade, as somebody finds it who starts the program for the first time on a small notebook. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PlanningInTheProgramTest {
    /** Not deleted: a program just closed may still write its caches for a moment. */
    @TempDir(cleanup = CleanupMode.NEVER) Path home;

    @Test void aShareFromTheScreenerReachesTheStrategiesTheChartAndThePlan() throws Exception {
        try (DemoDesk desk = DemoDesk.start(home, "2026-03-02T11:30:00Z")) {
            onFx(() -> {
                desk.stage().setWidth(1366);
                desk.stage().setHeight(768);
                return null;
            });
            desk.run(new WorkspaceCommand.ActivatePerspective(PerspectiveTemplates.PLANNING_ID));
            await("the screener has hits without being asked", () -> onFx(() -> control("search-hits", TableView.class)
                    .filter(table -> table.getItems().size() > 2).isPresent()));
            String first = shown(desk);
            await("all are about the share the program starts with", () -> about(PanelKind.STRATEGIES, first) && about(PanelKind.TRADE_PLAN, first));

            for (int row = 0; row < 3 && first.equals(shown(desk)); row++) {
                int hit = row;
                onFx(() -> {
                    hits().getSelectionModel().clearAndSelect(hit);
                    hits().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
                    return null;
                });
                Thread.sleep(700);
            }
            String chosen = shown(desk);
            await("the strategies and the plan are about the hit: " + chosen,
                    () -> !chosen.equals(first) && about(PanelKind.STRATEGIES, chosen) && about(PanelKind.TRADE_PLAN, chosen));
            assertEquals(List.of(PanelKind.CHART, PanelKind.TRADE_PLAN, PanelKind.STRATEGIES), middle(desk), "in the windows that are there, without a new one");

            Thread.sleep(500);
            desk.shot("planning-small.png");
            assertEquals(List.of(), onFx(() -> sideways(desk)), "nothing has to be scrolled sideways, except a wide table in the middle");
        }
    }

    private static TableView<?> hits() {
        return control("search-hits", TableView.class).orElseThrow();
    }

    private static WorkspaceState state(DemoDesk desk) {
        return desk.workspace().state();
    }

    /** The share the chart shows. */
    private static String shown(DemoDesk desk) throws Exception {
        return onFx(() -> state(desk).selectionOf(state(desk).panelOfKind(PanelKind.CHART).orElseThrow().panelId()).orElseThrow().instrument().name());
    }

    private static boolean about(PanelKind window, String share) {
        return Stagehand.get().read(window.id(), 20, 1, "").contains(share);
    }

    private static List<PanelKind> middle(DemoDesk desk) throws Exception {
        return onFx(() -> state(desk).panels().stream().filter(panel -> state(desk).inCenter(panel.panelId())).map(PanelState::kind).sorted().toList());
    }

    /** The sideways scroll bars in sight, each with the control it belongs to; the tables in the middle have more to say than fits. */
    private static List<String> sideways(DemoDesk desk) {
        Set<Node> middle = desk.stage().getScene().getRoot().lookup(".workspace-area").lookupAll(".table-view .scroll-bar");
        return desk.stage().getScene().getRoot().lookupAll(".scroll-bar").stream()
                .filter(node -> node instanceof ScrollBar bar && bar.getOrientation() == Orientation.HORIZONTAL && bar.getWidth() > 0 && inSight(bar))
                .filter(bar -> !middle.contains(bar)).map(node -> String.valueOf(node.getParent())).toList();
    }

    private static boolean inSight(Node node) {
        for (Node step = node; step != null; step = step.getParent()) if (!step.isVisible()) return false;
        return true;
    }
}
