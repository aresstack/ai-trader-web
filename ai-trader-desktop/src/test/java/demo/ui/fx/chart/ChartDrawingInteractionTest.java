package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.HorizontalLineTool;
import com.aresstack.aitrader.analysis.drawing.TrendChannelTool;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartStyle;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.paint.Color;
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
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Draw, edit and delete with real mouse and key events on the chart canvas, in both themes. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartDrawingInteractionTest {
    private static final String VIOLET = "#8e5bd6";

    @Test void drawsEditsAndDeletesInMetallicAndDark() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        File directory = new File("build/chart-preview");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        try {
            for (boolean dark : List.of(false, true)) {
                WritableImage image = onFx(() -> exercise(dark));
                assertTrue(pixelsNear(image, Color.web(VIOLET)) > 300, "drawings visible, dark=" + dark);
                write(image, new File(directory, "drawings-" + (dark ? "dark" : "metal") + ".png"));
            }
        } finally {
            Platform.exit();
        }
    }

    private static WritableImage exercise(boolean dark) {
        CandleChart chart = new CandleChart();
        chart.setPeriod(AggregationPeriod.FIVE_MINUTES);
        chart.setStyle(ChartStyle.CANDLESTICK);
        chart.setCandles(sessions(5));
        chart.setDark(dark);
        Stage stage = new Stage();
        stage.setScene(new Scene(chart, 900, 520));
        stage.show();
        chart.layout();
        DrawingLayer layer = chart.drawings();
        layer.setDefaultStyle(new DrawingStyle(VIOLET, 2, null));
        Node canvas = chart.getChildrenUnmodifiable().get(0);

        // Trend channel: press-drag-release for the base line, then a click for the width.
        layer.setActiveTool(layer.tools().find(TrendChannelTool.ID).orElseThrow());
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 120, 330);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 300, 260);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 520, 200);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 520, 200);
        mouse(canvas, MouseEvent.MOUSE_MOVED, 320, 200);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 320, 200);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 320, 200);
        assertEquals(1, layer.drawings().size(), "channel created");
        assertNotNull(layer.activeTool(), "drawing mode stays until Escape");
        key(chart, KeyCode.ESCAPE);
        assertNull(layer.activeTool(), "Escape leaves drawing mode");

        ChartProjection projection = chart.projection();
        Drawing channel = layer.drawings().get(0);
        double offset = TrendChannelTool.offset(channel, projection);
        assertEquals(-65, offset, 2, "parallel line through the third click (base line at x 320 is y 265)");

        // Widen through the width handle.
        DrawingShape.Point handle = layer.tools().find(TrendChannelTool.ID).orElseThrow().handles(channel, projection).get(2);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, handle.x(), handle.y());
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, handle.x(), handle.y() - 30);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, handle.x(), handle.y() - 30);
        channel = layer.drawings().get(0);
        assertEquals(offset - 30, TrendChannelTool.offset(channel, projection), 1, "channel wider");

        // Move the whole channel by dragging its inside.
        double insideX = projection.x(channel.anchor(0)) + 60;
        double insideY = projection.y(channel.anchor(0)) - 20;
        double before = projection.x(channel.anchor(0));
        mouse(canvas, MouseEvent.MOUSE_PRESSED, insideX, insideY);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, insideX + 40, insideY + 25);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, insideX + 40, insideY + 25);
        Drawing moved = layer.drawings().get(0);
        assertEquals(before + 40, projection.x(moved.anchor(0)), 1, "moved in time");
        assertEquals(TrendChannelTool.offset(channel, projection), TrendChannelTool.offset(moved, projection), 1, "width kept");

        // Horizontal line keeps its price under zoom and an interval change.
        layer.setActiveTool(layer.tools().find(HorizontalLineTool.ID).orElseThrow());
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 700, 120);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 700, 120);
        key(chart, KeyCode.ESCAPE);
        Drawing level = layer.drawings().get(1);
        double price = level.anchor(0).price();
        assertEquals(projection.price(120), price, 1e-6);
        canvas.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, 400, 250, 400, 250, false, false, false, false, false, false,
                0, 40, 0, 40, ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
        chart.setPeriod(AggregationPeriod.FIFTEEN_MINUTES);
        chart.setCandles(sessions(15));
        chart.layout();
        assertEquals(price, layer.drawings().get(1).anchor(0).price(), "price unchanged");
        assertNotSame(projection, chart.projection());

        // Select by click and delete with the Delete key.
        double y = chart.projection().y(price);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 600, y + 2);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 600, y + 2);
        assertEquals(level.id(), layer.selected().orElseThrow().id());
        key(chart, KeyCode.DELETE);
        assertEquals(1, layer.drawings().size(), "line deleted");

        // Outside drawing mode a press on empty space still pans.
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 300, 450);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 300, 450);
        assertTrue(layer.selected().isEmpty());

        layer.select(layer.drawings().get(0).id());
        chart.refresh();
        WritableImage image = chart.snapshot(null, null);
        stage.close();
        return image;
    }

    private static void mouse(Node target, javafx.event.EventType<MouseEvent> type, double x, double y) {
        boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
        Event.fireEvent(target, new MouseEvent(type, x, y, x, y, MouseButton.PRIMARY, 1,
                false, false, false, false, down, false, false, false, false, false, null));
    }

    private static void key(Node target, KeyCode code) {
        Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private static List<Candle> sessions(int minutes) {
        java.util.Random random = new java.util.Random(11);
        List<Candle> candles = new ArrayList<>();
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneId.of("Europe/Berlin"));
        double price = 18_000;
        int perDay = 8 * 60 / minutes;
        for (int day = 0; day < 2; day++) {
            for (int i = 0; i < perDay; i++) {
                double open = price;
                double close = open + random.nextGaussian() * 10;
                candles.add(new Candle(start.plusDays(day).plusMinutes((long) minutes * i).toInstant(), decimal(open),
                        decimal(Math.max(open, close) + 4), decimal(Math.min(open, close) - 4), decimal(close),
                        decimal(1_000 + random.nextInt(9_000))));
                price = close;
            }
        }
        return candles;
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static int pixelsNear(WritableImage image, Color target) {
        PixelReader reader = image.getPixelReader();
        int count = 0;
        for (int y = 0; y < (int) image.getHeight(); y++) {
            for (int x = 0; x < (int) image.getWidth(); x++) {
                Color c = reader.getColor(x, y);
                if (Math.abs(c.getRed() - target.getRed()) < 0.08 && Math.abs(c.getGreen() - target.getGreen()) < 0.08
                        && Math.abs(c.getBlue() - target.getBlue()) < 0.08) count++;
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
        return task.get(20, TimeUnit.SECONDS);
    }
}
