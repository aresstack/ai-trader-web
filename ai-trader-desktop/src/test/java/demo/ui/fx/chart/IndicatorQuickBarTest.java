package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The quick bar in the chart footer: one pill per indicator, click hides, cross removes, state in the settings. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class IndicatorQuickBarTest {
    @Test void pillsMirrorTheIndicatorConfiguration() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null, null, List::of);
        List<PanelSettings.ChartSettings> reported = new ArrayList<>();
        HistoricalChartView view = onFx(() -> {
            HistoricalChartView chart = new HistoricalChartView(overview, new ConnectionController(broker));
            chart.setOnSettingsChanged(reported::add);
            Stage stage = new Stage();
            Scene scene = new Scene(chart, 900, 420);
            Theme.DARK.apply(scene);
            stage.setScene(scene);
            stage.show();
            chart.applySettings(new PanelSettings.ChartSettings(ChartRange.ONE_YEAR, AggregationPeriod.ONE_DAY, ChartStyle.CANDLESTICK, true,
                    List.of(new PanelSettings.OverlaySpec("SMA", Map.of("period", "50.0")),
                            new PanelSettings.OverlaySpec("SMA", Map.of("period", "200.0"), true, "#E040FB"),
                            new PanelSettings.OverlaySpec("RSI", Map.of("period", "14.0"))), List.of()));
            chart.applyCss();
            chart.layout();
            UiPreview.write(chart, "chart-quick-bar-dark.png");
            return chart;
        });
        onFx(() -> {
            List<ToggleButton> pills = view.lookup("#chart-quick-bar").lookupAll(".indicator-pill").stream().map(node -> (ToggleButton) node).toList();
            assertEquals(3, pills.size(), "one pill per configured indicator");
            assertTrue(pills.get(0).isSelected() && !pills.get(1).isSelected() && pills.get(2).isSelected(), "the hidden one is unselected");
            IndicatorSpec sma50 = IndicatorSpec.of(IndicatorType.SMA).with("period", 50);
            assertFalse(view.isIndicatorHidden(sma50));
            // A click hides the indicator; the configuration and the colour stay and are reported as settings.
            pills.get(0).fire();
            assertTrue(view.isIndicatorHidden(sma50));
            PanelSettings.ChartSettings settings = reported.get(reported.size() - 1);
            assertEquals(3, settings.overlays().size(), "hiding keeps the indicator configured");
            assertTrue(settings.overlays().get(0).hidden());
            assertEquals("#E040FB", settings.overlays().get(1).colour(), "the user's colour survives");
            // The cross removes the indicator for good.
            Button remove = (Button) pills.get(2).lookup(".pill-remove");
            remove.fire();
            assertEquals(2, view.indicators().size());
            assertEquals(2, view.lookup("#chart-quick-bar").lookupAll(".indicator-pill").size());
            assertEquals(2, reported.get(reported.size() - 1).overlays().size());
            // The same configuration re-applied from the workspace changes nothing; a new colour does.
            view.applySettings(reported.get(reported.size() - 1));
            view.setIndicatorColour(sma50, "#00C853");
            assertEquals("#00C853", reported.get(reported.size() - 1).overlays().get(0).colour());
            return null;
        });
        // A small window frame decides the size: header and footer must not push the chart wider than the frame
        // (a 300 px chart window once showed its content 700 px wide, overhanging the frame on both sides).
        onFx(() -> {
            Scene scene = view.getScene();
            javafx.scene.layout.StackPane frame = new javafx.scene.layout.StackPane();
            // A Group as root leaves the frame its own size instead of stretching it to the scene.
            scene.setRoot(new javafx.scene.Group(frame));
            frame.getChildren().add(view);
            frame.resize(300, 260);
            frame.applyCss();
            frame.layout();
            assertEquals(0, view.minWidth(-1), "the chart view imposes no minimum width");
            assertEquals(300, view.getWidth(), 0.5, "the chart fills exactly the frame");
            assertEquals(0, view.getLayoutX(), 0.5, "and does not overhang it");
            javafx.scene.Node footer = view.lookup(".chart-footer");
            assertNotNull(footer.getClip(), "whatever does not fit in the footer is cut at its edge");
            return null;
        });
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
