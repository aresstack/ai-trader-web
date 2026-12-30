package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.timeframe.MultiTimeframeAnalysis;
import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframeMode;
import com.aresstack.aitrader.domain.Candle;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Render the multi-timeframe chart with synthetic series ending at one price, light and dark. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class MultiTimeframeChartRenderTest {
    @Test void rendersAllTimeframesOnOneScale() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        MultiTimeframeAnalysis analysis = synthetic();
        for (boolean dark : new boolean[] {false, true}) {
            WritableImage image = onFx(() -> {
                MultiTimeframeChart chart = new MultiTimeframeChart(analysis);
                chart.setDark(dark);
                chart.setMode(TimeframeMode.ABSOLUTE);
                // The reference layers rest on the longest daily history: averages, 52-week marks and zones.
                com.aresstack.aitrader.analysis.reference.ReferenceLevels levels = new com.aresstack.aitrader.analysis.reference.ReferenceAnalysis()
                        .compute(analysis.candles(Timeframe.EIGHT_YEARS)).orElseThrow();
                assertTrue(levels.average(200).isPresent(), "the 200-day line exists for eight years of candles");
                chart.setLevels(levels);
                Stage stage = new Stage();
                stage.setScene(new Scene(chart, 900, 480));
                stage.show();
                chart.layout();
                UiPreview.write(chart, dark ? "timeframes-dark.png" : "timeframes-metal.png");
                if (dark) {
                    chart.setMode(TimeframeMode.RELATIVE_TO_CURRENT);
                    chart.layout();
                    UiPreview.write(chart, "timeframes-reference-relative-dark.png");
                    chart.setMode(TimeframeMode.ABSOLUTE);
                    chart.layout();
                }
                WritableImage shot = chart.snapshot(null, null);
                if (dark) {
                    // Hover over the 1J line near 30 % and keep the synchronised markers for review.
                    javafx.scene.Node canvas = chart.getChildrenUnmodifiable().get(0);
                    javafx.geometry.Point2D local = new javafx.geometry.Point2D(300, 300);
                    javafx.geometry.Point2D screen = canvas.localToScreen(local);
                    canvas.fireEvent(new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_MOVED,
                            local.getX(), local.getY(), screen.getX(), screen.getY(), javafx.scene.input.MouseButton.NONE, 0,
                            false, false, false, false, false, false, false, false, false, false, null));
                    chart.layout();
                    UiPreview.write(chart, "timeframes-hover-dark.png");
                    // Hover the incomplete 8J line: its axis must show the full eight years, the first three empty.
                    Timeframe[] hovered = new Timeframe[1];
                    chart.setOnHover(timeframe -> hovered[0] = timeframe);
                    for (double y = 20; y < 440 && hovered[0] != Timeframe.EIGHT_YEARS; y += 2) {
                        javafx.geometry.Point2D onLong = new javafx.geometry.Point2D(600, y);
                        javafx.geometry.Point2D onLongScreen = canvas.localToScreen(onLong);
                        canvas.fireEvent(new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_MOVED,
                                onLong.getX(), onLong.getY(), onLongScreen.getX(), onLongScreen.getY(), javafx.scene.input.MouseButton.NONE, 0,
                                false, false, false, false, false, false, false, false, false, false, null));
                        chart.layout();
                    }
                    assertEquals(Timeframe.EIGHT_YEARS, hovered[0], "the eight year line is reachable by the pointer");
                    UiPreview.write(chart, "timeframes-hover-long-dark.png");
                    // Hovering a tag at the left edge highlights its line like hovering the line itself.
                    hovered[0] = null;
                    for (double y = 20; y < 440 && hovered[0] != Timeframe.THREE_WEEKS; y += 2) {
                        javafx.geometry.Point2D onTag = new javafx.geometry.Point2D(20, y);
                        javafx.geometry.Point2D onTagScreen = canvas.localToScreen(onTag);
                        canvas.fireEvent(new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_MOVED,
                                onTag.getX(), onTag.getY(), onTagScreen.getX(), onTagScreen.getY(), javafx.scene.input.MouseButton.NONE, 0,
                                false, false, false, false, false, false, false, false, false, false, null));
                        chart.layout();
                    }
                    assertEquals(Timeframe.THREE_WEEKS, hovered[0], "the 3W tag highlights the 3W line");
                    UiPreview.write(chart, "timeframes-hover-tag-dark.png");
                }
                stage.close();
                return shot;
            });
            int coloured = 0;
            for (int y = 0; y < image.getHeight(); y += 2) {
                for (int x = 0; x < image.getWidth(); x += 2) {
                    Color colour = image.getPixelReader().getColor(x, y);
                    if (colour.getSaturation() > 0.35) coloured++;
                }
            }
            assertTrue(coloured > 400, "ten coloured lines expected, saturated samples: " + coloured);
        }
    }

    /**
     * Random walks that all end at 100; the longer the timeframe, the wider its swing. The eight
     * year series deliberately holds only five years of candles so the empty stretch of missing
     * history is part of the review image.
     */
    static MultiTimeframeAnalysis synthetic() {
        MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis();
        Random random = new Random(11);
        Instant now = Instant.parse("2026-12-18T16:30:00Z");
        for (Timeframe timeframe : Timeframe.values()) {
            int count = switch (timeframe) {
                case ONE_DAY -> 510;
                case ONE_AND_HALF_WEEKS -> 960;
                case THREE_WEEKS -> 504;
                case SIX_WEEKS -> 42;
                case THREE_MONTHS -> 91;
                case SIX_MONTHS -> 182;
                case ONE_YEAR -> 365;
                case TWO_YEARS -> 730;
                case FOUR_YEARS -> 1460;
                case EIGHT_YEARS -> 1826;
            };
            long minutes = switch (timeframe.period()) {
                case ONE_MINUTE -> 1;
                case FIFTEEN_MINUTES -> 15;
                case ONE_HOUR -> 60;
                default -> 24 * 60;
            };
            double swing = 2.5 * (Timeframe.values().length - timeframe.ordinal());
            double amplitude = swing / Math.sqrt(count);
            double drift = 0.4 * (Timeframe.values().length - timeframe.ordinal()) / count;
            double[] closes = new double[count];
            closes[count - 1] = 100;
            for (int i = count - 2; i >= 0; i--) closes[i] = Math.max(5, closes[i + 1] - random.nextGaussian() * amplitude - drift);
            List<Candle> candles = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                BigDecimal close = BigDecimal.valueOf(closes[i]).setScale(2, RoundingMode.HALF_UP);
                Instant time = now.minus((count - 1 - i) * minutes, ChronoUnit.MINUTES);
                candles.add(new Candle(time, close, close, close, close, 1_000));
            }
            analysis.put(timeframe, candles);
        }
        return analysis;
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
