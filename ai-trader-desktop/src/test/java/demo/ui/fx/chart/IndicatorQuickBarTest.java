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
            javafx.scene.Parent bar = (javafx.scene.Parent) view.lookup("#chart-quick-bar");
            assertTrue(view.lookup("#chart-header").equals(bar.getParent()), "the legend sits in the price row");
            assertEquals(0, bar.getParent().getChildrenUnmodifiable().indexOf(bar), "top left, nothing in front of it");
            List<ToggleButton> boxes = bar.lookupAll(".indicator-box").stream().map(node -> (ToggleButton) node).toList();
            assertEquals(4, boxes.size(), "one box per configured indicator, the volume first");
            assertEquals("chart-indicator-volume", boxes.get(0).getId());
            List<ToggleButton> pills = boxes.subList(1, 4);
            assertTrue(pills.get(0).isSelected() && !pills.get(1).isSelected() && pills.get(2).isSelected(), "the hidden one is unselected");
            assertTrue(pills.get(0).getTooltip().getText().startsWith("SMA 50 · Gleitender Durchschnitt"), pills.get(0).getTooltip().getText());
            assertTrue(pills.get(0).getStyle().contains("-fx-background-color: #"), "a shown indicator fills its box with its colour");
            assertTrue(pills.get(1).getStyle().contains("-fx-background-color: transparent"), "a hidden one keeps the box without the filling");
            assertNull(bar.lookup(".pill-remove"), "no cross: the context menu removes");
            IndicatorSpec sma50 = IndicatorSpec.of(IndicatorType.SMA).with("period", 50);
            assertFalse(view.isIndicatorHidden(sma50));
            // A click hides the indicator; the configuration and the colour stay and are reported as settings.
            pills.get(0).fire();
            assertTrue(view.isIndicatorHidden(sma50));
            PanelSettings.ChartSettings settings = reported.get(reported.size() - 1);
            assertEquals(3, settings.overlays().size(), "hiding keeps the indicator configured");
            assertTrue(settings.overlays().get(0).hidden());
            assertEquals("#E040FB", settings.overlays().get(1).colour(), "the user's colour survives");
            // The context menu removes the indicator for good.
            javafx.scene.control.ContextMenu menu = ((ToggleButton) bar.lookupAll(".indicator-box").stream().toList().get(3)).getContextMenu();
            menu.getOnShowing().handle(null);
            menu.getItems().stream().filter(item -> "Entfernen".equals(item.getText())).findFirst().orElseThrow().fire();
            assertEquals(3, view.indicators().size());
            assertEquals(3, bar.lookupAll(".indicator-box").size());
            assertEquals(2, reported.get(reported.size() - 1).overlays().size());
            // The same configuration re-applied from the workspace changes nothing; a new colour does.
            view.applySettings(reported.get(reported.size() - 1));
            view.setIndicatorColour(sma50, "#00C853");
            assertEquals("#00C853", reported.get(reported.size() - 1).overlays().get(0).colour());
            // "Ton" sits next to "Farbe": the sound is chosen like the colour and kept with the indicator.
            ToggleButton smaBox = (ToggleButton) bar.lookupAll(".indicator-box").stream().toList().get(1);
            smaBox.getContextMenu().getOnShowing().handle(null);
            javafx.scene.control.Menu tone = (javafx.scene.control.Menu) smaBox.getContextMenu().getItems().stream()
                    .filter(item -> "Ton".equals(item.getText())).findFirst().orElseThrow();
            List<String> offered = tone.getItems().stream().map(javafx.scene.control.MenuItem::getText).filter(java.util.Objects::nonNull).toList();
            assertEquals("Kein Ton", offered.get(0));
            assertTrue(offered.contains("Harfe") && offered.contains("Klingt, wenn: SMA 50 kreuzt SMA 200"), offered.toString());
            tone.getItems().stream().filter(item -> "Marimba".equals(item.getText())).findFirst().orElseThrow().fire();
            assertEquals("marimba", reported.get(reported.size() - 1).overlays().get(0).sound());
            smaBox = (ToggleButton) bar.lookupAll(".indicator-box").stream().toList().get(1);
            assertTrue(smaBox.getTooltip().getText().contains("Ton: Marimba · Kurs kreuzt die Linie"), smaBox.getTooltip().getText());
            view.setIndicatorSound(sma50, demo.ui.fx.sound.IndicatorSound.HARP, "SMA 200");
            assertEquals("harfe|SMA 200", reported.get(reported.size() - 1).overlays().get(0).sound());
            view.applySettings(reported.get(reported.size() - 1));
            assertEquals(java.util.Optional.of(demo.ui.fx.sound.IndicatorSound.HARP), view.indicatorTone(sma50).sound());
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
