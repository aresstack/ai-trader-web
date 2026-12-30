package demo.ui.fx.timeframe;

import com.aresstack.aitrader.application.workspace.PanelSettings;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.MultiTimeframeView;
import demo.ui.fx.Theme;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.PanelHeader;
import demo.ui.fx.window.DockWidget;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ToggleButton;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** In the running program: the switch to the multi-timeframe view stands beside the volume, in both views at one place. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TimeframeSwitchTest {
    @TempDir Path home;

    @AfterEach void back() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
    }

    @Test void theSwitchStandsBesideTheVolumeAndLeadsBackFromThere() throws Exception {
        try (DemoDesk program = DemoDesk.open(home)) {
            String panel = program.call("view_open", Map.of("kind", "chart", "instrument", "Demo Automobil")).split(" ")[1];
            DockWidget window = onFx(() -> all(program.stage().getScene().getRoot(), PanelHost.class).map(host -> host.widget(panel))
                    .filter(Objects::nonNull).findFirst().orElseThrow());
            await("the volume's box", () -> onFx(() -> !shown(window, "#chart-indicator-volume").isEmpty()));

            Bounds volume = onFx(() -> place(shown(window, "#chart-indicator-volume").getFirst()));
            Bounds before = onFx(() -> place(toggle(window)));
            assertTrue(before.getMinX() >= volume.getMaxX() && before.getMinX() - volume.getMaxX() < 6, volume + " and " + before);
            assertEquals(volume.getCenterY(), before.getCenterY(), 1);
            assertFalse(onFx(() -> all(window, PanelHeader.class).anyMatch(bar -> bar.lookup("#chart-timeframes") != null)), "not in the title bar");

            onFx(() -> {
                toggle(window).fire();
                return null;
            });
            await("the other view", () -> onFx(() -> all(window, MultiTimeframeView.class).anyMatch(TimeframeSwitchTest::seen)));
            await("its figures", () -> onFx(() -> !shown(window, ".figure-value").isEmpty()));
            assertTrue(onFx(() -> toggle(window).isSelected()));
            Bounds after = onFx(() -> place(toggle(window)));
            assertEquals(before.getMinX(), after.getMinX(), 0.5, "a second click where the mouse is leads back");
            assertEquals(before.getMinY(), after.getMinY(), 0.5);
            assertTrue(((PanelSettings.ChartSettings) program.workspace().state().panel(panel).orElseThrow().settings()).analysis(), "kept with the window");
            program.shot("timeframe-switch.png");
            onFx(() -> {
                ThemeManager.get().preview(Theme.DARK);
                return null;
            });
            program.shot("timeframe-switch-dark.png");

            // An advisor finds it by its name in both views, and reads the lines of the other one.
            String read = program.call("view_read", Map.of("panel", panel));
            assertTrue(read.contains(TimeframeSwitch.NAME) && read.contains("Zeiträume im Vergleich"), read);
            program.call("view_set", Map.of("panel", panel, "setting", TimeframeSwitch.NAME, "value", "aus"));
            await("the chart again", () -> onFx(() -> !shown(window, "#chart-tools").isEmpty()));
            assertFalse(onFx(() -> toggle(window).isSelected()));

            // As narrow as a window gets the legend has no room for it; the settings of the chart lead there as well.
            onFx(() -> {
                ((ButtonBase) shown(window, "#chart-settings").getFirst()).fire();
                ContextMenu menu = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).findFirst().orElseThrow();
                menu.getItems().stream().filter(entry -> TimeframeSwitch.NAME.equals(entry.getText())).findFirst().orElseThrow().fire();
                menu.hide();
                return null;
            });
            await("the other view by the menu", () -> onFx(() -> toggle(window).isSelected()));
            onFx(() -> {
                ((ButtonBase) toggle(window)).fire();
                return null;
            });
            await("and back", () -> onFx(() -> !shown(window, "#chart-tools").isEmpty()));
        }
    }

    private static ToggleButton toggle(Parent window) {
        List<Node> seen = shown(window, "#chart-timeframes");
        assertEquals(1, seen.size(), "one switch at a time");
        return (ToggleButton) seen.getFirst();
    }

    private static List<Node> shown(Parent window, String selector) {
        return window.lookupAll(selector).stream().filter(TimeframeSwitchTest::seen).toList();
    }

    private static boolean seen(Node node) {
        for (Node at = node; at != null; at = at.getParent()) if (!at.isVisible()) return false;
        return true;
    }

    private static Bounds place(Node node) {
        return node.localToScene(node.getLayoutBounds());
    }

    private static <T extends Node> Stream<T> all(Parent root, Class<T> kind) {
        return root.getChildrenUnmodifiable().stream().flatMap(child -> kind.isInstance(child) ? Stream.of(kind.cast(child))
                : child instanceof Parent parent ? all(parent, kind) : Stream.empty());
    }
}
