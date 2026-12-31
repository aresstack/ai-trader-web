package demo.ui.fx;

import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.settings.MemoryPreferences;
import demo.ui.fx.shell.PanelHost;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * In the running program, with a real mouse: a share is compared with its index, its industry and another
 * share, the coloured boxes hide and remove the lines, and all of it is still there after another range and
 * after a restart.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartComparisonTest {
    static {
        // A run that was stopped halfway leaves its choices on the computer; they must not decide here.
        MemoryPreferences.use();
    }

    @TempDir Path home;
    private Robot robot;

    @Test void aShareBesideItsIndexItsIndustryAndAnotherShare() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            robot = onFx(Robot::new);
            onFx(() -> { desk.stage().setX(10); desk.stage().setY(10); return null; });
            String panel = desk.call("view_open", Map.of("kind", "chart", "instrument", "Lumoptic Devices")).split(" ")[1];
            HistoricalChartView view = view(desk, panel);
            desk.call("view_set", Map.of("panel", panel, "setting", "Zeitraum", "value", ChartRange.ONE_YEAR.toString()));
            await("the chart", () -> onFx(() -> !view.chart().candles().isEmpty()));

            click(find(view, "#chart-compare"), MouseButton.PRIMARY);
            Node index = awaited("#comparison-index");
            click(index, MouseButton.PRIMARY);
            await("the line of the index", () -> said(view).matches("Vergleich seit .*Demo-US-Index [+-][0-9,]+ %"));
            click(awaited("#comparison-sector"), MouseButton.PRIMARY);
            await("the line of the industry", () -> said(view).matches("Vergleich seit .*Demo-US-Index .*, Technologie [+-][0-9,]+ %"));

            // Another share comes from the search; Enter takes the first hit.
            onFx(() -> { ((TextField) popup("#comparison-search").lookup(".text-field")).requestFocus(); return null; });
            for (KeyCode key : List.of(KeyCode.D, KeyCode.E, KeyCode.M, KeyCode.O, KeyCode.SPACE, KeyCode.B, KeyCode.A, KeyCode.N, KeyCode.K, KeyCode.ENTER)) type(key);
            await("the line of the share", () -> said(view).contains("Demo Bank"));
            // Three are enough: everything else is greyed out and says why.
            await("the rest cannot be chosen", () -> onFx(() -> {
                Node other = popup("#comparison-xx");
                return other != null && other.getParent().getOpacity() < 1;
            }));
            type(KeyCode.ESCAPE);
            desk.shot("chart-comparison.png");

            // What is compared is part of the window, and so are the patterns chosen in it.
            onFx(() -> { view.setPatterns(Set.of(PatternKind.DOUBLE_TOP)); return null; });
            await("the patterns are kept", () -> List.of(PatternKind.DOUBLE_TOP.id()).equals(settings(desk, panel).patterns()));
            assertEquals(3, settings(desk, panel).comparisons().size());

            // The boxes: a click hides, a right click removes.
            click(find(view, "#chart-comparison-sector"), MouseButton.PRIMARY);
            await("hidden", () -> said(view).contains("ausgeblendet"));
            click(find(view, "#chart-comparison-sector"), MouseButton.SECONDARY);
            await("the menu", () -> onFx(() -> menu() != null));
            assertEquals(List.of("Farbe", "Einblenden", "Entfernen"), onFx(() -> menu().getItems().stream().map(MenuItem::getText).filter(text -> text != null).toList()));
            onFx(() -> { menu().getItems().getLast().fire(); menu().hide(); return null; });
            await("removed", () -> onFx(() -> view.comparison().specs().size() == 2));

            // Another range asks for all of them again, and nothing chosen gets lost.
            desk.call("view_set", Map.of("panel", panel, "setting", "Zeitraum", "value", ChartRange.THREE_MONTHS.toString()));
            await("the lines over the new range", () -> said(view).contains("Demo-US-Index") && said(view).contains("Demo Bank") && !said(view).contains("geladen"));
            assertEquals(List.of(PatternKind.DOUBLE_TOP.id()), settings(desk, panel).patterns());
            Thread.sleep(1200);
        }

        try (DemoDesk desk = DemoDesk.open(home)) {
            // A window gets another id with every start, and the desk has a second chart of the share: this is the one that compares.
            String panel = onFx(() -> desk.application().workspaces().active().state().panels().stream()
                    .filter(one -> one.settings() instanceof PanelSettings.ChartSettings chart && !chart.comparisons().isEmpty())
                    .map(PanelState::panelId).findFirst().orElseThrow(() -> new AssertionError("no chart compares after the restart")));
            HistoricalChartView view = view(desk, panel);
            assertEquals(2, settings(desk, panel).comparisons().size(), "kept over a restart");
            assertEquals(List.of(PatternKind.DOUBLE_TOP.id()), settings(desk, panel).patterns());
            await("the lines are back by themselves", () -> said(view).contains("Demo Bank") && !said(view).contains("geladen"));
            // The next share in the same window is compared with its own index.
            Instrument next = desk.application().context().overview().findInstruments("Demo Chemie").instruments().getFirst();
            onFx(() -> { view.showSelection(next, desk.application().context().overview().listings(next).getFirst()); return null; });
            await("the other market's index", () -> said(view).contains("Demo-Index 12") && !said(view).contains("Demo-US-Index"));
        }
    }

    // ── Helpers ────────────────────────────────────────────────

    private static String said(HistoricalChartView view) throws Exception {
        return onFx(() -> String.join("\n", view.comparison().describe()));
    }

    /** What is kept of this window. */
    private static PanelSettings.ChartSettings settings(DemoDesk desk, String panel) throws Exception {
        return onFx(() -> (PanelSettings.ChartSettings) desk.application().workspaces().active().state().panel(panel).orElseThrow().settings());
    }

    private static HistoricalChartView view(DemoDesk desk, String panel) throws Exception {
        HistoricalChartView[] found = new HistoricalChartView[1];
        await("the chart " + panel, () -> onFx(() -> {
            found[0] = inside(desk.stage().getScene().getRoot(), panel);
            return found[0] != null;
        }));
        return found[0];
    }

    /** The chart in the window with this id. */
    private static HistoricalChartView inside(Node node, String panel) {
        if (node instanceof PanelHost host && host.widget(panel) != null) return chart(host.widget(panel));
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) {
            HistoricalChartView view = inside(child, panel);
            if (view != null) return view;
        }
        return null;
    }

    private static HistoricalChartView chart(Node node) {
        if (node instanceof HistoricalChartView view) return view;
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) {
            HistoricalChartView view = chart(child);
            if (view != null) return view;
        }
        return null;
    }

    private static Node find(HistoricalChartView view, String selector) throws Exception {
        await(selector, () -> onFx(() -> view.lookup(selector) != null));
        return onFx(() -> view.lookup(selector));
    }

    private static Node awaited(String selector) throws Exception {
        await(selector, () -> onFx(() -> popup(selector) != null));
        return onFx(() -> popup(selector));
    }

    /** A node of an open popup; "#comparison-xx" is any row of a security named by its invented ISIN that is not ticked. */
    private static Node popup(String selector) {
        for (Window window : Window.getWindows()) {
            if (!(window instanceof javafx.stage.Popup) || !window.isShowing() || window.getScene().getRoot().lookup("#comparison-search") == null) continue;
            if (!selector.equals("#comparison-xx")) return window.getScene().getRoot().lookup(selector);
            return window.getScene().getRoot().lookupAll(".check-box").stream()
                    .filter(node -> node.getId().startsWith("comparison-xx") && !((javafx.scene.control.CheckBox) node).isSelected()).findFirst().orElse(null);
        }
        return null;
    }

    private static ContextMenu menu() {
        return Window.getWindows().stream().filter(window -> window instanceof ContextMenu && window.isShowing()).map(ContextMenu.class::cast).findFirst().orElse(null);
    }

    private void click(Node node, MouseButton button) throws Exception {
        Point2D at = onFx(() -> {
            Bounds bounds = node.localToScreen(node.getLayoutBounds());
            return new Point2D(bounds.getMinX() + Math.min(12, bounds.getWidth() / 2), bounds.getCenterY());
        });
        onFx(() -> { robot.mouseMove(at.add(1, 0)); robot.mouseMove(at); return null; });
        Thread.sleep(120);
        onFx(() -> { robot.mousePress(button); return null; });
        Thread.sleep(40);
        onFx(() -> { robot.mouseRelease(button); return null; });
        Thread.sleep(150);
    }

    private void type(KeyCode key) throws Exception {
        onFx(() -> { robot.keyType(key); return null; });
        Thread.sleep(30);
    }
}
