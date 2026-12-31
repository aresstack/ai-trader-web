package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.reference.TrendHorizon;
import com.aresstack.aitrader.analysis.reference.TrendReading;
import com.aresstack.aitrader.analysis.reference.TrendWords;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.evidence.Situation;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.MultiTimeframeView;
import demo.ui.fx.Theme;
import demo.ui.fx.settings.MemoryPreferences;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.theme.ThemeManager;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Popup;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** In the running program: a chart says in words where its security is heading, and so does the multi-timeframe view. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartTrendTest {
    static {
        // A run that was stopped halfway leaves its choices on the computer; they must not decide here.
        MemoryPreferences.use();
    }

    private static final List<String> PLACES = List.of("#chart-trend-short", "#chart-trend-medium", "#chart-trend-long");
    @TempDir Path home;

    @AfterEach void back() throws Exception {
        fx(() -> {
            TrendControl.show(true);
            ThemeManager.get().preview(Theme.METAL);
        });
    }

    @Test void bothViewsTellTheTrendInWords() throws Exception {
        try (DemoDesk program = DemoDesk.open(home)) {
            String panel = program.call("view_open", Map.of("kind", "chart", "instrument", "Demo Automobil")).split(" ")[1];
            Parent window = window(program, panel);
            program.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(10, 10, 1000, 460)));
            HistoricalChartView view = onFx(() -> all(window, HistoricalChartView.class).findFirst().orElseThrow());
            await("the three trends", () -> onFx(() -> PLACES.stream().allMatch(place -> shown(window, place).size() == 1)));

            List<TrendReading> readings = onFx(() -> view.trend().readings());
            assertEquals(List.of(TrendHorizon.values()), readings.stream().map(TrendReading::horizon).toList());
            assertEquals(readings.stream().map(TrendWords::brief).toList(), onFx(() -> texts(window)));
            assertTrue(onFx(() -> said(window, "#chart-trend-short")).contains(" Schnitt der letzten 20 Handelstage ("), "the rule is in the tooltip");
            assertTrue(onFx(() -> said(window, "#chart-trend-long")).contains(" Schnitt der letzten 200 Handelstage ("));
            Bounds first = onFx(() -> place(shown(window, "#chart-trend-short").getFirst()));
            pictures(program, "chart-trend");

            // An advisor reads the three sentences and points at one of them.
            String read = program.call("view_read", Map.of("panel", panel));
            for (TrendReading reading : readings) assertTrue(read.contains(TrendWords.sentence(reading)), read);
            assertTrue(program.call("view_point", Map.of("panel", panel, "item", "trend:medium")).length() > 0);
            await("the medium one is marked", () -> onFx(() -> demo.ui.fx.present.Spotlight.get().showing()));
            program.call("view_point_end", Map.of());

            // The other view says the same at the same place.
            fx(() -> ((ButtonBase) shown(window, "#chart-timeframes").getFirst()).fire());
            await("the other view", () -> onFx(() -> all(window, MultiTimeframeView.class).anyMatch(ChartTrendTest::seen)));
            await("its trends", () -> onFx(() -> PLACES.stream().allMatch(place -> shown(window, place).size() == 1)));
            assertEquals(readings.stream().map(TrendWords::brief).toList(), onFx(() -> texts(window)));
            Bounds second = onFx(() -> place(shown(window, "#chart-trend-short").getFirst()));
            assertEquals(first.getMinY(), second.getMinY(), 1);
            await("the figures below", () -> onFx(() -> !shown(window, ".figure-value").isEmpty()));
            pictures(program, "timeframe-trend");
            read = program.call("view_read", Map.of("panel", panel));
            assertTrue(read.contains(TrendWords.sentence(readings.getFirst())), read);
            fx(() -> ((ButtonBase) shown(window, "#chart-timeframes").getFirst()).fire());
        }
    }

    @Test void aNarrowWindowShortensTheWordsAndKeepsThemInTheMenu() throws Exception {
        try (DemoDesk program = DemoDesk.open(home)) {
            String panel = program.call("view_open", Map.of("kind", "chart", "instrument", "Demo Automobil")).split(" ")[1];
            Parent window = window(program, panel);
            HistoricalChartView view = onFx(() -> all(window, HistoricalChartView.class).findFirst().orElseThrow());
            program.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(10, 10, 1000, 400)));
            await("the whole phrases", () -> onFx(() -> !shown(window, "#chart-trend-long").isEmpty()));
            boolean words = false, none = false;
            for (double width = 1000; width >= 240; width -= 20) {
                program.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(10, 10, width, 400)));
                String at = "at " + width;
                fx(() -> {
                    window.applyCss();
                    window.layout();
                });
                List<Label> entries = onFx(() -> shown(window, ".trend-entry").stream().map(Label.class::cast).toList());
                assertTrue(entries.isEmpty() || entries.size() == 3, at + ": all three or none, " + entries);
                Bounds row = onFx(() -> place(window.lookup("#chart-header"))), tools = onFx(() -> place(shown(window, "#chart-tools").getFirst()));
                assertTrue(tools.getMaxX() <= row.getMaxX() + 0.5, at + ": the tools stay whole");
                for (Label entry : entries) {
                    assertTrue(onFx(() -> entry.getWidth() >= entry.prefWidth(-1) - 0.5), at + ": " + entry.getText() + " is cut");
                    assertTrue(onFx(() -> place(entry)).getMaxX() <= tools.getMinX(), at + ": " + entry.getText() + " runs into the tools");
                }
                words |= !entries.isEmpty() && entries.getFirst().getText().equals("kurz");
                none |= entries.isEmpty();
                if (width == 480 || width == 340) program.shot("chart-trend-" + (int) width + ".png");
            }
            assertTrue(words, "shorter first");
            assertTrue(none, "and away in the narrowest window");

            // What the row has no room for stands in the settings of the chart, and there an advisor points.
            program.call("view_point", Map.of("panel", panel, "item", "trend:short"));
            await("the settings are marked", () -> onFx(() -> demo.ui.fx.present.Spotlight.get().target() == shown(window, "#chart-settings").getFirst()));
            program.call("view_point_end", Map.of());
            List<MenuItem> entries = onFx(() -> trend(view));
            assertEquals(onFx(() -> view.trend().readings()).stream().map(TrendWords::sentence).toList(), entries.subList(0, 3).stream().map(MenuItem::getText).toList());
            assertEquals("chart-trend-shown", entries.getLast().getId());
            program.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(10, 10, 1000, 400)));
            await("the phrases again", () -> onFx(() -> !shown(window, "#chart-trend-long").isEmpty()));
            fx(() -> {
                CheckMenuItem entry = (CheckMenuItem) trend(view).getLast();
                // As a click on it: the item changes first and then says so.
                entry.setSelected(false);
                entry.fire();
            });
            assertTrue(onFx(() -> shown(window, ".trend-entry")).isEmpty(), "whoever does not want them switches them off");
            assertFalse(TrendControl.shown());
            assertFalse(program.call("view_read", Map.of("panel", panel)).contains("Kurzfristig"));
            program.call("view_set", Map.of("panel", panel, "setting", TrendControl.NAME, "value", "eingeblendet"));
            await("back again", () -> onFx(() -> !shown(window, "#chart-trend-long").isEmpty()));
        }
    }

    @Test void aWarrantHasTheTrendOfItsShareAndItsOwnPriceNone() throws Exception {
        try (DemoDesk program = DemoDesk.open(home)) {
            String panel = program.run(WorkspaceCommand.OpenPanel.fresh(com.aresstack.aitrader.application.workspace.PanelKind.CHART));
            program.run(WorkspaceCommand.SelectInstrument.of(com.aresstack.aitrader.application.workspace.WorkspaceState.DEFAULT_GROUP, program.instrument("DEMO-OC1")));
            program.run(WorkspaceCommand.ConfigureChart.productPrices(panel, false));
            Parent window = window(program, panel);
            program.run(new WorkspaceCommand.MovePanel(panel, new PanelBounds(10, 10, 1000, 460)));
            await("the trends of the share", () -> onFx(() -> PLACES.stream().allMatch(place -> shown(window, place).size() == 1)));

            // A click shows what became of such trends; one without a direction has nothing to show.
            HistoricalChartView view = onFx(() -> all(window, HistoricalChartView.class).findFirst().orElseThrow());
            for (TrendReading reading : onFx(() -> view.trend().readings())) {
                boolean moves = reading.trend() == Situation.Trend.UP || reading.trend() == Situation.Trend.DOWN;
                fx(() -> click(shown(window, "#chart-trend-" + reading.horizon().name().toLowerCase(java.util.Locale.ROOT)).getFirst()));
                assertEquals(moves, onFx(() -> cards().count() == 1), TrendWords.brief(reading));
                fx(() -> cards().toList().forEach(Popup::hide));
            }

            fx(() -> ((ButtonBase) program.stage().getScene().lookup("#product-swap-" + panel)).fire());
            await("the price of the warrant itself has no trend", () -> onFx(() -> shown(window, ".trend-entry").isEmpty()));
            fx(() -> ((ButtonBase) program.stage().getScene().lookup("#product-swap-" + panel)).fire());
            await("the share again", () -> onFx(() -> shown(window, "#chart-trend-long").size() == 1));
        }
    }

    private static Stream<Popup> cards() {
        return Window.getWindows().stream().filter(Popup.class::isInstance).map(Popup.class::cast)
                .filter(popup -> popup.isShowing() && popup.getContent().stream().anyMatch(node -> node.lookup("#evidence-title") != null));
    }

    private static List<MenuItem> trend(HistoricalChartView view) {
        ((ButtonBase) view.lookup("#chart-settings")).fire();
        ContextMenu menu = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).filter(Window::isShowing).findFirst().orElseThrow();
        Menu entry = (Menu) menu.getItems().stream().filter(item -> TrendControl.NAME.equals(item.getText())).findFirst().orElseThrow();
        menu.hide();
        return List.copyOf(entry.getItems());
    }

    private static List<String> texts(Parent window) {
        return shown(window, ".trend-entry").stream().map(entry -> ((Label) entry).getText()).toList();
    }

    private static String said(Parent window, String place) {
        return ((Label) shown(window, place).getFirst()).getTooltip().getText();
    }

    private static Parent window(DemoDesk program, String panel) throws Exception {
        Callable<Optional<Parent>> there = () -> all(program.stage().getScene().getRoot(), PanelHost.class).map(host -> (Parent) host.widget(panel)).filter(Objects::nonNull).findFirst();
        await("the window", () -> onFx(there).isPresent());
        return onFx(there).orElseThrow();
    }

    private static void pictures(DemoDesk program, String name) throws Exception {
        program.shot(name + ".png");
        fx(() -> ThemeManager.get().preview(Theme.DARK));
        program.shot(name + "-dark.png");
        fx(() -> ThemeManager.get().preview(Theme.METAL));
    }

    private static void click(Node node) {
        Bounds box = node.localToScreen(node.getLayoutBounds()), scene = place(node);
        node.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, scene.getCenterX(), scene.getCenterY(), box.getCenterX(), box.getCenterY(), MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, true, false, true, null));
    }

    private static List<Node> shown(Parent window, String selector) {
        return window.lookupAll(selector).stream().filter(ChartTrendTest::seen).toList();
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

    private interface Step {
        void run() throws Exception;
    }

    private static void fx(Step step) throws Exception {
        onFx((Callable<Void>) () -> {
            step.run();
            return null;
        });
    }
}
