package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.advanced.FibonacciFanTool;
import com.aresstack.aitrader.analysis.drawing.advanced.FibonacciRetracementTool;
import com.aresstack.aitrader.analysis.drawing.advanced.FreehandTool;
import com.aresstack.aitrader.analysis.drawing.advanced.GannFanTool;
import com.aresstack.aitrader.analysis.drawing.advanced.RegressionChannelTool;
import com.aresstack.aitrader.analysis.drawing.advanced.TextTool;
import com.aresstack.aitrader.analysis.drawing.advanced.TriangleTool;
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
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Draw, edit and delete the advanced tools with real mouse events, in Metallic and Dark. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AdvancedDrawingInteractionTest {
    private static final String ORANGE = "#e07b1a";

    @Test void drawsEditsAndDeletesAdvancedToolsInBothThemes() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        File directory = new File("build/chart-preview");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        try {
            for (boolean dark : List.of(false, true)) {
                WritableImage image = onFx(() -> exercise(dark));
                assertTrue(pixelsNear(image, Color.web(ORANGE)) > 500, "drawings visible, dark=" + dark);
                write(image, new File(directory, "advanced-drawings-" + (dark ? "dark" : "metal") + ".png"));
            }
        } finally {
            Platform.exit();
        }
    }

    private static WritableImage exercise(boolean dark) {
        CandleChart chart = new CandleChart();
        chart.setPeriod(AggregationPeriod.FIFTEEN_MINUTES);
        chart.setStyle(ChartStyle.CANDLESTICK);
        chart.setCandles(sessions());
        chart.setDark(dark);
        Stage stage = new Stage();
        stage.setScene(new Scene(chart, 900, 520));
        stage.show();
        chart.layout();
        DrawingLayer layer = chart.drawings();
        layer.setDefaultStyle(new DrawingStyle(ORANGE, 2, null));
        layer.setPrompter(prompt -> Optional.of("Doppeltop"));
        Node canvas = chart.getChildrenUnmodifiable().get(0);

        // Fibonacci retracement by press-drag-release.
        drag(layer, canvas, FibonacciRetracementTool.ID, 120, 330, 380, 120);
        Drawing fib = layer.drawings().get(0);
        ChartProjection projection = chart.projection();
        assertEquals(projection.price(330), fib.anchor(0).price(), 1e-6);
        assertEquals(projection.price(120), fib.anchor(1).price(), 1e-6);
        layer.updateSelected(drawing -> FibonacciRetracementTool.EXTENSIONS.apply(drawing, true));
        assertTrue(FibonacciRetracementTool.EXTENSIONS.isOn(layer.drawings().get(0)), "menu option applies to the selection");

        // Fan, Gann fan and regression channel.
        drag(layer, canvas, FibonacciFanTool.ID, 420, 330, 520, 240);
        drag(layer, canvas, GannFanTool.ID, 420, 200, 470, 170);
        drag(layer, canvas, RegressionChannelTool.ID, 100, 300, 700, 300);
        Drawing regression = layer.drawings().get(3);
        assertTrue(RegressionChannelTool.channel(regression, projection).isPresent(), "channel fitted over the candles");

        // Triangle by three clicks.
        layer.setActiveTool(layer.tools().find(TriangleTool.ID).orElseThrow());
        click(canvas, 600, 100);
        mouse(canvas, MouseEvent.MOUSE_MOVED, 700, 60);
        click(canvas, 700, 60);
        mouse(canvas, MouseEvent.MOUSE_MOVED, 760, 140);
        click(canvas, 760, 140);
        key(chart, KeyCode.ESCAPE);
        assertEquals(3, layer.drawings().get(4).anchors().size());

        // Text asks for its text when placed.
        layer.setActiveTool(layer.tools().find(TextTool.ID).orElseThrow());
        click(canvas, 640, 200);
        key(chart, KeyCode.ESCAPE);
        assertEquals("Doppeltop", layer.drawings().get(5).attribute(TextTool.TEXT));

        // Freehand records the drag and stores a thinned out curve.
        layer.setActiveTool(layer.tools().find(FreehandTool.ID).orElseThrow());
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 150, 330);
        int recorded = 1;
        for (int x = 155; x <= 400; x += 5) {
            mouse(canvas, MouseEvent.MOUSE_DRAGGED, x, 330 - (x - 150) * 0.3);
            recorded++;
        }
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 400, 255);
        key(chart, KeyCode.ESCAPE);
        Drawing curve = layer.drawings().get(6);
        assertTrue(curve.anchors().size() < recorded / 4, "straight stroke thinned out: " + curve.anchors().size());

        // Move the triangle by dragging its inside, then delete the text.
        Drawing triangle = layer.drawings().get(4);
        double before = projection.x(triangle.anchor(0));
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 690, 100);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 650, 110);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 650, 110);
        assertEquals(before - 40, projection.x(layer.drawings().get(4).anchor(0)), 2, "triangle moved");

        layer.select(layer.drawings().get(5).id());
        key(chart, KeyCode.DELETE);
        assertEquals(6, layer.drawings().size(), "text deleted");
        assertTrue(layer.drawings().stream().noneMatch(d -> d.tool().equals(TextTool.ID)));

        layer.select(regression.id());
        chart.refresh();
        WritableImage image = chart.snapshot(null, null);
        stage.close();
        return image;
    }

    private static void drag(DrawingLayer layer, Node canvas, String tool, double x1, double y1, double x2, double y2) {
        layer.setActiveTool(layer.tools().find(tool).orElseThrow());
        mouse(canvas, MouseEvent.MOUSE_PRESSED, x1, y1);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, (x1 + x2) / 2, (y1 + y2) / 2);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, x2, y2);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, x2, y2);
        layer.setActiveTool(null);
    }

    private static void click(Node canvas, double x, double y) {
        mouse(canvas, MouseEvent.MOUSE_PRESSED, x, y);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, x, y);
    }

    private static void mouse(Node target, javafx.event.EventType<MouseEvent> type, double x, double y) {
        boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
        Event.fireEvent(target, new MouseEvent(type, x, y, x, y, MouseButton.PRIMARY, 1,
                false, false, false, false, down, false, false, false, false, false, null));
    }

    private static void key(Node target, KeyCode code) {
        Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private static List<Candle> sessions() {
        Random random = new Random(5);
        List<Candle> candles = new ArrayList<>();
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneId.of("Europe/Berlin"));
        double price = 18_000;
        for (int day = 0; day < 3; day++) {
            for (int i = 0; i < 32; i++) {
                double open = price;
                double close = open + random.nextGaussian() * 12 + 2;
                candles.add(new Candle(start.plusDays(day).plusMinutes(15L * i).toInstant(), decimal(open),
                        decimal(Math.max(open, close) + 5), decimal(Math.min(open, close) - 5), decimal(close),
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
