package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartStyle;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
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

/** Render every chart style with synthetic candles and keep PNGs for visual review. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CandleChartRenderTest {
    @Test void rendersAllStylesWithAxesAndVolume() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        List<Candle> candles = syntheticSessions();
        File directory = new File("build/chart-preview");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        try {
            for (ChartStyle style : ChartStyle.values()) {
                WritableImage image = onFx(() -> render(candles, style));
                assertTrue(coloredPixels(image) > 500, style + " renders no series");
                write(image, new File(directory, style.name().toLowerCase() + ".png"));
            }
            // The closing price of an index carries the day's whole volume: the other bars stay readable.
            List<Candle> closing = new ArrayList<>(candles);
            Candle last = closing.removeLast();
            closing.add(new Candle(last.time(), last.open(), last.high(), last.low(), last.close(), decimal(11_025_045)));
            WritableImage cut = onFx(() -> render(closing, ChartStyle.CANDLESTICK));
            WritableImage plain = onFx(() -> render(candles, ChartStyle.CANDLESTICK));
            write(cut, new File(directory, "volume-cut-off.png"));
            assertTrue(coloredPixels(cut) > coloredPixels(plain) * 0.9, "the volume bars are flattened by one figure");
            onFx(() -> {
                theDatesRunBehindTheCandles(candles);
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    /** The upright line above a date runs through the middle of its candle and must not cut the wick. */
    private static void theDatesRunBehindTheCandles(List<Candle> candles) {
        CandleChart chart = new CandleChart();
        chart.setPeriod(AggregationPeriod.FIVE_MINUTES);
        chart.setCandles(candles);
        Stage stage = new Stage();
        stage.setScene(new Scene(chart, 1200, 700));
        stage.show();
        chart.layout();
        PixelReader image = chart.snapshot(null, null).getPixelReader();
        var places = chart.projection();
        int checked = 0;
        for (int i = 0; i < candles.size(); i++) {
            Candle candle = candles.get(i);
            double x = places.xOfIndex(i);
            double high = places.y(candle.high().doubleValue()), body = places.y(candle.open().max(candle.close()).doubleValue());
            if (x < places.left() || x > places.right() || body - high < 6) continue;
            var colour = image.getColor((int) x, (int) ((high + body) / 2));
            assertTrue(Math.abs(colour.getRed() - colour.getGreen()) > 0.2, "the wick of the candle at " + candle.time() + " is cut");
            checked++;
        }
        stage.close();
        assertTrue(checked > 20, "too few wicks to tell: " + checked);
    }

    private static WritableImage render(List<Candle> candles, ChartStyle style) {
        CandleChart chart = new CandleChart();
        chart.setCaption("Synthetischer Index · Testbörse (TST) · EUR · 5 Minuten");
        chart.setPeriod(AggregationPeriod.FIVE_MINUTES);
        chart.setStyle(style);
        chart.setCandles(candles);
        Stage stage = new Stage();
        stage.setScene(new Scene(chart, 900, 520));
        stage.show();
        chart.layout();
        WritableImage image = chart.snapshot(null, null);
        stage.close();
        return image;
    }

    private static List<Candle> syntheticSessions() {
        Random random = new Random(7);
        List<Candle> candles = new ArrayList<>();
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneId.systemDefault());
        double price = 18_000;
        for (int day = 0; day < 3; day++) {
            for (int i = 0; i < 102; i++) {
                double open = price;
                double close = open + random.nextGaussian() * 12;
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

    private static int coloredPixels(WritableImage image) {
        PixelReader reader = image.getPixelReader();
        int count = 0;
        for (int y = 50; y < (int) image.getHeight() - 30; y++) {
            for (int x = 10; x < (int) image.getWidth() - 80; x++) {
                var color = reader.getColor(x, y);
                if (Math.abs(color.getRed() - color.getGreen()) > 0.2 || Math.abs(color.getBlue() - color.getRed()) > 0.2) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void write(WritableImage image, File file) throws Exception {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = image.getPixelReader();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) buffered.setRGB(x, y, reader.getArgb(x, y));
        }
        ImageIO.write(buffered, "png", file);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
