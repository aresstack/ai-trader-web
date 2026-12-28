package demo.ui.fx.chart;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.domain.Candle;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The area under the price: it holds the volume and the indicator panes, folds away with the arrow
 * under the price axis and takes no room by itself when nothing lies in it, e.g. the volume of an
 * index without turnover. And the price for the title bar, which takes it out of the chart's row.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartLowerAreaTest {
    @Test void lowerAreaFoldsAndHidesItselfWhenEmpty() throws Exception {
        start();
        List<Candle> candles = PatternRenderTest.candles();
        List<Candle> silent = candles.stream().map(candle -> new Candle(candle.time(), candle.open(), candle.high(),
                candle.low(), candle.close(), BigDecimal.ZERO)).toList();
        onFx(() -> {
            CandleChart chart = new CandleChart();
            chart.setDark(true);
            StackPane frame = new StackPane(chart);
            frame.getStyleClass().add("root");
            Stage stage = new Stage();
            Scene scene = new Scene(frame, 900, 520);
            Theme.DARK.apply(scene);
            stage.setScene(scene);
            stage.show();
            chart.setCandles(candles);
            frame.applyCss();
            frame.layout();
            Node fold = chart.lookup("#chart-lower-fold");
            assertTrue(chart.hasVolume());
            assertTrue(chart.lowerHeight() > 60, "the volume has its area: " + chart.lowerHeight());
            assertTrue(fold.isVisible(), "something lies under the price, so it can be folded away");
            assertTrue(fold.getLayoutX() > 900 - 76, "the arrow sits under the price axis: " + fold.getLayoutX());
            UiPreview.write(frame, "chart-lower-open-dark.png");

            List<Boolean> heard = new java.util.ArrayList<>();
            chart.setOnLowerCollapsed(heard::add);
            fold.getOnMouseClicked().handle(click());
            frame.layout();
            assertTrue(chart.lowerCollapsed());
            assertEquals(List.of(true), heard);
            assertEquals(0, chart.lowerHeight(), 0.5, "folded away, the price has the whole height");
            assertTrue(fold.isVisible(), "the arrow stays to bring the area back");
            UiPreview.write(frame, "chart-lower-folded-dark.png");
            fold.getOnMouseClicked().handle(click());
            frame.layout();
            assertTrue(chart.lowerHeight() > 60);

            // An index: no turnover in any candle. The volume stays configured but takes no room, and
            // with nothing under the price there is nothing to fold.
            chart.setCandles(silent);
            frame.layout();
            assertFalse(chart.hasVolume());
            assertEquals(0, chart.lowerHeight(), 0.5);
            assertFalse(fold.isVisible());
            // Switched off, the same.
            chart.setCandles(candles);
            chart.setShowVolume(false);
            frame.layout();
            assertEquals(0, chart.lowerHeight(), 0.5);
            assertFalse(fold.isVisible());
            stage.close();
            return null;
        });
    }

    @Test void priceMovesIntoTheTitleBarWhileItsCopyIsOnScreen() throws Exception {
        start();
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null, listing -> null, List::of);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        onFx(() -> {
            HistoricalChartView view = new HistoricalChartView(overview, new ConnectionController(broker));
            HBox title = new HBox();
            title.getStyleClass().add("panel-header");
            VBox frame = new VBox(title, view);
            frame.getStyleClass().add("root");
            Stage stage = new Stage();
            Scene scene = new Scene(frame, 900, 480);
            Theme.DARK.apply(scene);
            stage.setScene(scene);
            stage.show();
            frame.applyCss();
            frame.layout();
            Label price = (Label) view.lookup("#chart-price");
            assertTrue(price.getParent().isVisible(), "without a title bar the price stays in the chart's row");
            Node quote = view.titleQuote();
            assertSame(quote, view.titleQuote());
            title.getChildren().add(quote);
            frame.applyCss();
            frame.layout();
            assertFalse(price.getParent().isManaged(), "in the title bar, the row leaves it out");
            assertNotNull(quote.lookup("#chart-title-price"));
            // The volume is the first box of the legend; removing it switches the volume off.
            view.applySettings(view.settings().withShowVolume(true));
            assertNotNull(view.lookup("#chart-indicator-volume"));
            assertTrue(view.settings().showVolume());
            assertTrue(view.settings().overlays().isEmpty(), "a shown volume is the switch alone");
            view.setIndicatorHidden(view.indicators().getFirst(), true);
            assertFalse(view.settings().showVolume());
            assertEquals("VOLUME", view.settings().overlays().getFirst().type());
            assertTrue(view.settings().overlays().getFirst().hidden(), "hidden, it stays configured");
            var hidden = view.settings();
            view.setIndicatorHidden(view.indicators().getFirst(), false);
            assertTrue(view.settings().showVolume());
            view.applySettings(hidden);
            assertEquals(hidden, view.settings(), "and comes back hidden from the workspace");
            view.applySettings(hidden.withShowVolume(false).withOverlays(List.of()));
            assertNull(view.lookup("#chart-indicator-volume"));
            view.applySettings(view.settings().withShowVolume(true));
            assertNotNull(view.lookup("#chart-indicator-volume"), "settings from before the volume was an indicator");
            // Every indicator at once: the legend is a row of small squares with the drawn symbols.
            List<com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec> all = new java.util.ArrayList<>();
            for (var type : com.aresstack.aitrader.analysis.indicator.IndicatorType.values()) {
                if (type != com.aresstack.aitrader.analysis.indicator.IndicatorType.VOLUME) all.add(
                        com.aresstack.aitrader.analysis.indicator.IndicatorSpec.of(type).toOverlay().withHidden(all.size() % 7 == 3));
            }
            view.applySettings(view.settings().withOverlays(all));
            frame.applyCss();
            frame.layout();
            frame.layout();
            java.util.Set<Node> boxes = view.lookup("#chart-quick-bar").lookupAll(".indicator-box");
            assertEquals(31, boxes.size());
            for (Node box : boxes) {
                if (!box.isManaged()) continue;
                assertEquals(24, box.getBoundsInLocal().getWidth(), 0.5, box.getId() + " is a square");
                assertEquals(24, box.getBoundsInLocal().getHeight(), 0.5, box.getId() + " is a square");
            }
            UiPreview.write(frame, "chart-indicator-boxes-dark.png");
            view.applySettings(view.settings().withOverlays(List.of()));
            title.getChildren().clear();
            assertTrue(price.getParent().isManaged());
            stage.close();
            view.close();
            return null;
        });
    }

    private static javafx.scene.input.MouseEvent click() {
        return new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0,
                javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, false, false, false, true, false, false, null);
    }

    private static void start() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
