package demo.ui.fx.timeframe;

import com.aresstack.aitrader.analysis.timeframe.MultiTimeframeAnalysis;
import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframePreferences;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.chart.MultiTimeframeChart;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The preferences dialog in both themes, and a chart drawn with a custom palette and a reduced ladder. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TimeframePreferencesRenderTest {
    @Test void rendersTheDialogAndAppliesACustomLadderToTheChart() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        for (Theme theme : Theme.values()) {
            String suffix = theme == Theme.DARK ? "dark" : "metal";
            onFx(() -> {
                // The dialog is modal; render its content pane directly for the preview image.
                javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
                dialog.setTitle("Zeiträume und Farben");
                demo.ui.fx.ui.Dialogs.decorate(dialog);
                Stage stage = new Stage();
                TimeframePreferences custom = TimeframePreferences.defaults().withEnabled(Timeframe.FOUR_YEARS, false)
                        .withColour(Timeframe.ONE_DAY, "#00C853");
                TimeframeSettings.get().update(custom);
                var pane = new javafx.scene.layout.StackPane();
                stage.setScene(new Scene(pane, 520, 420));
                theme.apply(stage.getScene());
                stage.show();
                // Open the real dialog non-modally on the FX thread by building it through its public entry.
                javafx.application.Platform.runLater(() -> TimeframePreferencesDialog.show(stage));
                return stage;
            });
            Thread.sleep(600);
            Stage dialogStage = onFx(() -> javafx.stage.Window.getWindows().stream()
                    .filter(window -> window instanceof Stage s && "Zeiträume und Farben".equals(s.getTitle()))
                    .map(window -> (Stage) window).findFirst().orElse(null));
            assertNotNull(dialogStage, "the preferences dialog is showing");
            onFx(() -> {
                var root = dialogStage.getScene().getRoot();
                root.applyCss();
                root.layout();
                CheckBox fourYears = (CheckBox) root.lookup("#timeframe-enabled-FOUR_YEARS");
                assertFalse(fourYears.isSelected(), "the stored preference is shown");
                ColorPicker oneDay = (ColorPicker) root.lookup("#timeframe-colour-ONE_DAY");
                assertEquals("#00C853", TimeframePreferencesDialog.hex(oneDay.getValue()));
                UiPreview.write(root, "timeframe-settings-" + suffix + ".png");
                dialogStage.close();
                return null;
            });
            onFx(() -> {
                for (javafx.stage.Window window : List.copyOf(javafx.stage.Window.getWindows())) {
                    if (window instanceof Stage s) s.close();
                }
                return null;
            });
        }
        // The chart follows a palette and a reduced ladder: green 1T, no 4J.
        WritableImage image = onFx(() -> {
            MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis();
            Instant now = Instant.parse("2026-12-18T16:30:00Z");
            for (Timeframe timeframe : List.of(Timeframe.ONE_DAY, Timeframe.ONE_YEAR, Timeframe.FOUR_YEARS)) {
                List<com.aresstack.aitrader.domain.Candle> candles = new ArrayList<>();
                int count = timeframe == Timeframe.ONE_DAY ? 120 : 365;
                for (int i = 0; i < count; i++) {
                    BigDecimal close = BigDecimal.valueOf(100 + Math.sin(i / 9.0) * (timeframe.ordinal() + 2));
                    candles.add(new com.aresstack.aitrader.domain.Candle(now.minus((long) (count - 1 - i) * (timeframe.intraday() ? 5 : 1440), ChronoUnit.MINUTES),
                            close, close, close, close, 1));
                }
                analysis.put(timeframe, candles);
            }
            MultiTimeframeChart chart = new MultiTimeframeChart(analysis);
            chart.setPalette(timeframe -> timeframe == Timeframe.ONE_DAY ? "#00C853" : timeframe.colour());
            chart.setVisible(Timeframe.FOUR_YEARS, false);
            chart.setDark(true);
            Stage stage = new Stage();
            stage.setScene(new Scene(chart, 700, 360));
            stage.show();
            chart.layout();
            UiPreview.write(chart, "timeframes-custom-dark.png");
            WritableImage shot = chart.snapshot(null, null);
            stage.close();
            return shot;
        });
        int green = 0;
        int violet = 0;
        for (int y = 0; y < image.getHeight(); y += 2) {
            for (int x = 0; x < image.getWidth(); x += 2) {
                Color colour = image.getPixelReader().getColor(x, y);
                if (colour.getGreen() > 0.7 && colour.getRed() < 0.2 && colour.getBlue() < 0.5) green++;
                if (colour.getBlue() > 0.8 && colour.getRed() > 0.4 && colour.getGreen() < 0.5) violet++;
            }
        }
        assertTrue(green > 50, "the custom green 1T line is drawn, samples: " + green);
        assertEquals(0, violet, "the hidden 4J line leaves no violet behind");
        TimeframeSettings.get().update(TimeframePreferences.defaults());
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
