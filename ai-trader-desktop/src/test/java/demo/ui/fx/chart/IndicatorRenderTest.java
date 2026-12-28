package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Overlays on the price scale and oscillator panes below, rendered in both themes. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class IndicatorRenderTest {
    @Test void rendersOverlaysAndPanesInBothThemes() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        List<Candle> candles = synthetic();
        List<IndicatorSpec> specs = List.of(IndicatorSpec.of(IndicatorType.SMA), IndicatorSpec.of(IndicatorType.BOLLINGER),
                IndicatorSpec.of(IndicatorType.SUPERTREND), IndicatorSpec.of(IndicatorType.RSI), IndicatorSpec.of(IndicatorType.MACD));
        List<IndicatorResult> results = new Ta4jIndicatorEngine().computeAll(specs, candles);
        assertEquals(5, results.size());
        for (boolean dark : new boolean[] {false, true}) {
            WritableImage plain = onFx(() -> render(candles, List.of(), dark, null));
            WritableImage image = onFx(() -> render(candles, results, dark, dark ? "indicators-dark.png" : "indicators-metal.png"));
            int before = coloured(plain, 0, (int) plain.getHeight());
            int after = coloured(image, 0, (int) image.getHeight());
            assertTrue(after > before + 400, "indicator lines add colour: " + before + " -> " + after);
            // The lower third hosts the RSI and MACD panes; without indicators it only shows volume bars.
            int lowerBefore = coloured(plain, (int) (plain.getHeight() * 0.55), (int) (plain.getHeight() * 0.8));
            int lowerAfter = coloured(image, (int) (image.getHeight() * 0.55), (int) (image.getHeight() * 0.8));
            assertTrue(lowerAfter > lowerBefore, "panes draw below the price: " + lowerBefore + " -> " + lowerAfter);
        }
        // The catalogue additions: dots, envelopes, period extremes and three more panes.
        List<IndicatorSpec> extended = List.of(IndicatorSpec.of(IndicatorType.PARABOLIC_SAR), IndicatorSpec.of(IndicatorType.ENVELOPES),
                IndicatorSpec.of(IndicatorType.HIGHEST), IndicatorSpec.of(IndicatorType.LOWEST),
                IndicatorSpec.of(IndicatorType.STOCHASTIC_SLOW), IndicatorSpec.of(IndicatorType.ROC), IndicatorSpec.of(IndicatorType.WILLIAMS_R));
        List<IndicatorResult> extendedResults = new Ta4jIndicatorEngine().computeAll(extended, candles);
        for (boolean dark : new boolean[] {false, true}) {
            WritableImage plain = onFx(() -> render(candles, List.of(), dark, null));
            WritableImage image = onFx(() -> render(candles, extendedResults, dark,
                    dark ? "indicators-extended-dark.png" : "indicators-extended-metal.png"));
            int before = coloured(plain, 0, (int) plain.getHeight());
            int after = coloured(image, 0, (int) image.getHeight());
            assertTrue(after > before + 400, "extended indicators add colour: " + before + " -> " + after);
        }
        // Pivot levels as steps per day on the price scale, the two trend panes below.
        List<IndicatorSpec> pivots = List.of(IndicatorSpec.of(IndicatorType.PIVOT_POINTS), IndicatorSpec.of(IndicatorType.TREND_DETECTION),
                IndicatorSpec.of(IndicatorType.TRADERS_DYNAMIC));
        List<IndicatorResult> pivotResults = new Ta4jIndicatorEngine().computeAll(pivots, candles,
                new com.aresstack.aitrader.analysis.indicator.IndicatorContext(List.of(), ZoneId.systemDefault()));
        assertFalse(Double.isNaN(pivotResults.get(0).line("pivot").orElseThrow().at(candles.size() - 1)));
        for (boolean dark : new boolean[] {false, true}) {
            WritableImage plain = onFx(() -> render(candles, List.of(), dark, null));
            WritableImage image = onFx(() -> render(candles, pivotResults, dark,
                    dark ? "indicators-pivot-tdi-dark.png" : "indicators-pivot-tdi-metal.png"));
            int before = coloured(plain, 0, (int) plain.getHeight());
            int after = coloured(image, 0, (int) image.getHeight());
            assertTrue(after > before + 400, "pivot levels and trend panes add colour: " + before + " -> " + after);
        }
        // The picker popup with the active list, for the visual review of the dark theme.
        onFx(() -> {
            CandleChart chart = new CandleChart();
            Stage stage = new Stage();
            Scene scene = new Scene(chart, 700, 500);
            demo.ui.fx.Theme.DARK.apply(scene);
            stage.setScene(scene);
            stage.show();
            IndicatorPopup popup = new IndicatorPopup();
            popup.show(chart, specs);
            popup.getContent().get(0).applyCss();
            ((javafx.scene.Parent) popup.getContent().get(0)).layout();
            UiPreview.write(popup.getContent().get(0), "indicator-popup-dark.png");
            popup.hide();
            stage.close();
            return null;
        });
    }

    private static WritableImage render(List<Candle> candles, List<IndicatorResult> results, boolean dark, String file) {
        CandleChart chart = new CandleChart();
        chart.setPeriod(AggregationPeriod.FIVE_MINUTES);
        chart.setDark(dark);
        chart.setCandles(candles);
        chart.setIndicators(results);
        Stage stage = new Stage();
        stage.setScene(new Scene(chart, 960, 620));
        stage.show();
        chart.layout();
        if (file != null) UiPreview.write(chart, file);
        WritableImage image = chart.snapshot(null, null);
        stage.close();
        return image;
    }

    private static List<Candle> synthetic() {
        Random random = new Random(21);
        List<Candle> candles = new ArrayList<>();
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneId.systemDefault());
        double price = 18_000;
        for (int day = 0; day < 3; day++) {
            for (int i = 0; i < 102; i++) {
                double open = price;
                double close = open + random.nextGaussian() * 12 + (day == 1 ? 2 : -1);
                double high = Math.max(open, close) + random.nextDouble() * 8;
                double low = Math.min(open, close) - random.nextDouble() * 8;
                candles.add(new Candle(start.plusDays(day).plusMinutes(5L * i).toInstant(), decimal(open),
                        decimal(high), decimal(low), decimal(close), decimal(1_000 + random.nextInt(50_000))));
                price = close;
            }
        }
        return candles;
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static int coloured(WritableImage image, int fromY, int toY) {
        PixelReader reader = image.getPixelReader();
        int count = 0;
        for (int y = Math.max(0, fromY); y < Math.min((int) image.getHeight(), toY); y++) {
            for (int x = 10; x < (int) image.getWidth() - 80; x++) {
                Color colour = reader.getColor(x, y);
                if (colour.getSaturation() > 0.3 && colour.getBrightness() > 0.3) count++;
            }
        }
        return count;
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
