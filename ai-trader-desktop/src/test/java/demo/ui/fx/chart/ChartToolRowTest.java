package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.ui.FitRow;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The tools in the price row: drawings, patterns and indicators sit top right with larger icons,
 * the tools used last beside them, and in a narrow window whole parts leave the row instead of
 * being squeezed or cut.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartToolRowTest {
    @Test void toolsSitInThePriceRowAndGiveWayInANarrowWindow() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        List<Consumer<HistoricalDataSnapshot>> callbacks = new CopyOnWriteArrayList<>();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                throw new UnsupportedOperationException();
            }
            @Override public Subscription subscribe(Listing listing, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                callbacks.add(onSnapshot);
                return () -> { };
            }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), history, listing -> null, List::of);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        Listing listing = new Listing(new ListingId("DAX.XETR"), "DAX Performance-Index", "XETR", "Xetra", "EUR", BigDecimal.ONE);
        List<PanelSettings.ChartSettings> reported = new ArrayList<>();
        HistoricalChartView.clearRecentTools();
        StackPane frame = new StackPane();
        HistoricalChartView view = onFx(() -> {
            HistoricalChartView chart = new HistoricalChartView(overview, new ConnectionController(broker));
            chart.setOnSettingsChanged(reported::add);
            frame.getStyleClass().add("root");
            frame.getChildren().add(chart);
            Stage stage = new Stage();
            // A Group as root leaves the frame its own size instead of stretching it to the scene.
            Group root = new Group(frame);
            root.setAutoSizeChildren(false);
            Scene scene = new Scene(root, 1000, 520);
            Theme.DARK.apply(scene);
            stage.setScene(scene);
            stage.show();
            chart.openEntry(new WatchlistEntry("DAX", listing));
            return chart;
        });
        for (int waited = 0; callbacks.isEmpty() && waited < 50; waited++) Thread.sleep(100);
        assertFalse(callbacks.isEmpty(), "the chart asked for its candles");
        onFx(() -> {
            callbacks.getLast().accept(new HistoricalDataSnapshot(listing, AggregationPeriod.FIVE_MINUTES, PatternRenderTest.candles(), null, null));
            return null;
        });
        for (int waited = 0; onFx(() -> view.chart().patterns().isEmpty()) && waited < 50; waited++) Thread.sleep(100);
        assertFalse(onFx(() -> view.chart().patterns().isEmpty()), "patterns are marked without any setting");

        onFx(() -> {
            // Three indicators, so the footer carries their pills as well.
            view.applySettings(view.settings().withOverlays(List.of(
                    new PanelSettings.OverlaySpec("SMA", java.util.Map.of("period", "50.0")),
                    new PanelSettings.OverlaySpec("SMA", java.util.Map.of("period", "200.0")),
                    new PanelSettings.OverlaySpec("RSI", java.util.Map.of("period", "14.0")))));
            layout(frame, 900, 480);
            FitRow header = (FitRow) view.lookup("#chart-header");
            Node footer = view.lookup(".chart-footer");
            // Where the controls are.
            for (String id : List.of("#chart-drawings", "#chart-patterns", "#chart-indicators")) {
                Button button = (Button) view.lookup(id);
                assertTrue(inside(button, header), id + " sits in the price row");
                assertEquals(28, button.getWidth(), 0.5, id + " is toolbar sized");
            }
            for (String id : List.of("#chart-settings", "#chart-styles", "#chart-ranges")) {
                Node node = view.lookup(id);
                if (node != null && node.isVisible()) assertTrue(inside(node, (Parent) footer) || !inside(node, header), id + " stays below");
            }
            assertTrue(inside(view.lookup("#chart-settings"), (Parent) footer));
            // The music of the running price waits beside them and is off until asked for.
            assertTrue(inside(view.lookup("#chart-music"), (Parent) footer));
            assertFalse(((javafx.scene.control.ToggleButton) view.lookup("#chart-music")).isSelected());
            // The candle's values stand in the footer's centre, not above the plot.
            Labeled values = (Labeled) view.lookup("#chart-candle-values");
            Labeled extra = (Labeled) view.lookup("#chart-candle-extra");
            assertTrue(inside(values, (Parent) footer) && inside(extra, (Parent) footer));
            assertTrue(values.getText().matches("\\d\\d\\.\\d\\d\\.\\d\\d \\d\\d:\\d\\d   O .*   H .*   L .*   C .*"), values.getText());
            assertTrue(extra.getText().startsWith("V "), extra.getText());
            assertTrue(((FitRow) footer).shows(values));
            layout(frame, 1100, 480);
            assertTrue(((FitRow) footer).shows(extra), "with room, volume and change stand beside the prices");
            layout(frame, 900, 480);
            Bounds plot = view.chart().localToScene(view.chart().getBoundsInLocal());
            Bounds row = header.localToScene(header.getBoundsInLocal());
            assertEquals(row.getMaxY(), plot.getMinY(), 0.5, "the plot begins right under the price row");
            Bounds tools = view.lookup("#chart-tools").localToScene(view.lookup("#chart-tools").getBoundsInLocal());
            assertTrue(tools.getMaxX() > 900 - 16, "the tools are in the right corner: " + tools);
            // Nothing was used yet: no quick access, and it takes no room.
            Node recent = view.lookup("#chart-recent-tools");
            assertFalse(header.shows(recent));
            UiPreview.write(frame, "chart-tool-row-900-dark.png");

            // Using two drawing tools puts them into the quick access, newest first.
            List<DrawingTool> all = view.drawings().tools().all();
            view.drawings().setActiveTool(all.get(0));
            view.drawings().setActiveTool(all.get(3));
            view.drawings().setActiveTool(null);
            layout(frame, 900, 480);
            assertTrue(header.shows(recent));
            assertNotNull(view.lookup("#chart-recent-" + all.get(0).id()));
            Button quick = (Button) view.lookup("#chart-recent-" + all.get(3).id());
            assertEquals(List.of(all.get(3).id(), all.get(0).id()), HistoricalChartView.recentToolIds());
            quick.fire();
            assertSame(all.get(3), view.drawings().activeTool(), "a click on the quick access starts drawing");
            // A tool that is already there keeps its place.
            assertEquals(List.of(all.get(3).id(), all.get(0).id()), HistoricalChartView.recentToolIds());
            layout(frame, 900, 480);
            ((Button) view.lookup("#chart-recent-" + all.get(3).id())).fire();
            assertNull(view.drawings().activeTool(), "a second click ends it");
            layout(frame, 900, 480);
            UiPreview.write(frame, "chart-tool-row-900-recent-dark.png");

            // Narrow windows: whole parts leave, the quick access first; what stays is neither squeezed nor cut.
            boolean recentGone = false;
            for (int width : new int[] {700, 560, 460, 380, 300, 240}) {
                layout(frame, width, 420);
                UiPreview.write(frame, "chart-tool-row-" + width + "-dark.png");
                if (!header.shows(recent)) recentGone = true;
                else assertTrue(header.shows(view.lookup("#chart-header-search")), "the quick access leaves before anything else at " + width);
                if (((FitRow) footer).shows(view.lookup("#chart-candle-extra"))) {
                    assertTrue(((FitRow) footer).shows(view.lookup("#chart-candle-values")), "volume and change leave before the prices at " + width);
                }
                assertNothingSqueezed(header, width);
                assertNothingSqueezed((Parent) footer, width);
                for (String id : List.of("#chart-settings", "#chart-styles")) {
                    Bounds bounds = view.lookup(id).localToScene(view.lookup(id).getBoundsInLocal());
                    assertTrue(bounds.getMinX() >= -0.5 && bounds.getMaxX() <= width + 0.5, id + " is whole at " + width + ": " + bounds);
                }
                for (String id : List.of("#chart-price", "#chart-drawings", "#chart-patterns", "#chart-indicators")) {
                    Node node = view.lookup(id);
                    Bounds bounds = node.localToScene(node.getBoundsInLocal());
                    assertTrue(bounds.getMinX() >= -0.5 && bounds.getMaxX() <= width + 0.5, id + " is whole at " + width + ": " + bounds);
                }
            }
            assertTrue(recentGone, "the quick access is gone in a narrow window");
            layout(frame, 900, 480);
            assertTrue(header.shows(recent), "and back when there is room again");
            return null;
        });

        // All patterns out with one click and back; the selection is not touched.
        onFx(() -> {
            assertEquals(EnumSet.allOf(PatternKind.class), view.patterns(), "a new chart looks for every pattern");
            Button patterns = (Button) view.lookup("#chart-patterns");
            javafx.event.Event.fireEvent(patterns, rightClick());
            assertTrue(view.patternsHidden());
            assertTrue(reported.getLast().patternsHidden());
            assertNull(reported.getLast().patterns(), "hiding is not a selection");
            assertTrue(view.chart().patterns().isEmpty());
            assertTrue(patterns.getStyleClass().contains("tool-off"));
            layout(frame, 900, 480);
            UiPreview.write(frame, "chart-tool-row-patterns-hidden-dark.png");
            javafx.event.Event.fireEvent(patterns, rightClick());
            assertFalse(view.patternsHidden());
            assertFalse(reported.getLast().patternsHidden());
            // Restored from the workspace.
            int before = reported.size();
            view.applySettings(view.settings().withPatternsHidden(true));
            assertTrue(view.patternsHidden());
            assertEquals(before, reported.size());
            view.applySettings(view.settings().withPatternsHidden(false));
            return null;
        });
        for (int waited = 0; onFx(() -> view.chart().patterns().isEmpty()) && waited < 50; waited++) Thread.sleep(100);
        assertFalse(onFx(() -> view.chart().patterns().isEmpty()), "the patterns are back");

        // The menus drop down from the row.
        onFx(() -> {
            layout(frame, 900, 480);
            Stage stage = (Stage) view.getScene().getWindow();
            stage.setY(40);
            Button patterns = (Button) view.lookup("#chart-patterns");
            patterns.fire();
            javafx.stage.Window popup = javafx.stage.Window.getWindows().stream()
                    .filter(window -> window instanceof PatternPopup && window.isShowing()).findFirst().orElseThrow();
            Bounds button = patterns.localToScreen(patterns.getBoundsInLocal());
            assertTrue(popup.getY() >= button.getMaxY(), "the pattern list opens under its button: " + popup.getY() + " / " + button);
            Parent content = (Parent) ((PatternPopup) popup).getContent().get(0);
            content.applyCss();
            content.layout();
            UiPreview.write(content, "chart-tool-row-pattern-popup-dark.png");
            ((PatternPopup) popup).setHidden(true);
            assertTrue(view.patternsHidden(), "the eye in the list hides them as well");
            ((PatternPopup) popup).setHidden(false);
            popup.hide();
            view.close();
            stage.close();
            HistoricalChartView.clearRecentTools();
            return null;
        });
    }

    private static javafx.scene.input.MouseEvent rightClick() {
        return new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5,
                javafx.scene.input.MouseButton.SECONDARY, 1, false, false, false, false, false, false, true, false, false, true, null);
    }

    private static void layout(StackPane frame, double width, double height) {
        frame.resize(width, height);
        // Two passes: the row decides in the first what stays, the second places it.
        for (int pass = 0; pass < 3; pass++) {
            frame.applyCss();
            frame.layout();
        }
    }

    private static boolean inside(Node node, Parent ancestor) {
        for (Node parent = node; parent != null; parent = parent.getParent()) {
            if (parent == ancestor) return true;
        }
        return false;
    }

    /** Every control that is shown in the row has its full width and lies inside the row. */
    private static void assertNothingSqueezed(Parent row, double width) {
        for (Node node : row.lookupAll("*")) {
            // The search field lays out its own inside; the row answers for the field as a whole.
            if (!(node instanceof Labeled) || !shown(node, row) || "chart-diagnostics".equals(node.getId()) || "chart-status".equals(node.getId())
                    || node.getStyleClass().contains("search-clear")) continue;
            Region region = (Region) node;
            assertTrue(region.getWidth() >= region.prefWidth(-1) - 0.5,
                    node + " is squeezed at " + width + ": " + region.getWidth() + " of " + region.prefWidth(-1));
            Bounds bounds = node.localToScene(node.getBoundsInLocal());
            assertTrue(bounds.getMinX() >= -0.5 && bounds.getMaxX() <= width + 0.5, node + " is cut at " + width + ": " + bounds);
        }
    }

    private static boolean shown(Node node, Parent row) {
        for (Node parent = node; parent != null && parent != row; parent = parent.getParent()) {
            if (!parent.isVisible() || !parent.isManaged()) return false;
        }
        return true;
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
