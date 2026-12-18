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
                Stage stage = new Stage();
                stage.setScene(new Scene(chart, 900, 480));
                stage.show();
                chart.layout();
                UiPreview.write(chart, dark ? "timeframes-dark.png" : "timeframes-metal.png");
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
            assertTrue(coloured > 400, "six coloured lines expected, saturated samples: " + coloured);
        }
    }

    /** Six random walks that all end at 100; the longer the timeframe, the wider its swing. */
    static MultiTimeframeAnalysis synthetic() {
        MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis();
        Random random = new Random(11);
        Instant now = Instant.parse("2026-12-19T16:30:00Z");
        for (Timeframe timeframe : Timeframe.values()) {
            int count = switch (timeframe) {
                case ONE_DAY -> 120;
                case ONE_WEEK -> 160;
                case ONE_MONTH -> 22;
                case THREE_MONTHS -> 64;
                case ONE_YEAR -> 250;
                case FIVE_YEARS -> 260;
            };
            double amplitude = switch (timeframe) {
                case ONE_DAY -> 0.3;
                case ONE_WEEK -> 0.6;
                case ONE_MONTH -> 1.2;
                case THREE_MONTHS -> 1.6;
                case ONE_YEAR -> 2.4;
                case FIVE_YEARS -> 3.2;
            };
            double[] closes = new double[count];
            closes[count - 1] = 100;
            for (int i = count - 2; i >= 0; i--) closes[i] = closes[i + 1] - random.nextGaussian() * amplitude - amplitude * 0.08;
            List<Candle> candles = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                BigDecimal close = BigDecimal.valueOf(closes[i]).setScale(2, RoundingMode.HALF_UP);
                Instant time = now.minus((long) (count - 1 - i) * (timeframe.ordinal() < 4 ? 24 * 60 : 5), ChronoUnit.MINUTES);
                candles.add(new Candle(time, close, close, close, close, 1_000));
            }
            analysis.put(timeframe, candles);
        }
        return analysis;
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
