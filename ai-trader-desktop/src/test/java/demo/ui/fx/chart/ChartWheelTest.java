package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartStyle;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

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

/**
 * The mouse wheel over the chart with real scroll events: it does the same whatever was clicked
 * before, and the candle (and with Ctrl or Alt the price) under the mouse stays where it is.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartWheelTest {
    private enum Key { NONE, CTRL, SHIFT, ALT }

    @Test void wheelKeepsTheCandleUnderTheMouseAndNeverChangesItsMeaning() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            onFx(() -> {
                candleStaysUnderTheMouse(300, 300);
                candleStaysUnderTheMouse(300, 20);
                candleStaysUnderTheMouse(300, 780);
                candleStaysUnderTheMouse(12, 400);
                candleStaysUnderTheMouse(12, 30);
                candleStaysWhileCandlesArrive();
                wheelMeansTheSameAfterClicksAndDrags();
                modifiersChooseWhatMoves();
                priceAxisIsTakenOverOnlyOnPurpose();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    /** Zoom far out and back in at one spot: left edge, right edge, middle, many and few candles. */
    private static void candleStaysUnderTheMouse(int candles, double x) {
        CandleChart chart = chart(candles);
        Node canvas = chart.getChildrenUnmodifiable().get(0);
        int under = under(chart, x);
        for (int i = 0; i < 12; i++) {
            wheel(canvas, x, 200, -40, Key.NONE);
            assertEquals(under, under(chart, x), candles + " candles, out step " + i + " at x=" + x);
        }
        for (int i = 0; i < 30; i++) {
            wheel(canvas, x, 200, 40, Key.NONE);
            assertEquals(under, under(chart, x), candles + " candles, in step " + i + " at x=" + x);
        }
        assertTrue(chart.priceAutomatic(), "the plain wheel leaves the price axis automatic");
    }

    private static void candleStaysWhileCandlesArrive() {
        List<Candle> all = series(400);
        CandleChart chart = chart(300);
        Node canvas = chart.getChildrenUnmodifiable().get(0);
        // Zooming out at the latest candles leaves room right of them; new candles fill it and move nothing.
        wheel(canvas, 400, 200, -40, Key.NONE);
        int under = under(chart, 400);
        for (int size = 301; size <= 310; size++) {
            chart.setCandles(all.subList(0, size));
            chart.layout();
            wheel(canvas, 400, 200, size % 2 == 0 ? 40 : -40, Key.NONE);
            assertEquals(under, under(chart, 400), "candle under the mouse with " + size + " candles");
        }
    }

    private static void wheelMeansTheSameAfterClicksAndDrags() {
        CandleChart chart = chart(300);
        Node canvas = chart.getChildrenUnmodifiable().get(0);
        // Clicks on both axes and a slanted drag through the plot, as a user does without thinking.
        click(canvas, 860, 200);
        click(canvas, 400, 510);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 400, 200, false);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 430, 260, false);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 430, 260, false);
        assertTrue(chart.priceAutomatic(), "clicks and plot drags leave the price axis automatic");
        double before = chart.projection().price(100);
        int shown = chart.visibleCandles().size();
        wheel(canvas, 400, 200, 40, Key.NONE);
        assertTrue(chart.visibleCandles().size() < shown, "wheel zooms the time axis");
        assertTrue(chart.priceAutomatic());
        assertNotEquals(before, chart.projection().price(100), "automatic price axis fits the candles shown");
    }

    private static void modifiersChooseWhatMoves() {
        CandleChart chart = chart(300);
        Node canvas = chart.getChildrenUnmodifiable().get(0);
        int shown = chart.visibleCandles().size();
        int first = chart.firstVisible();

        // Alt: only the price axis, around the price under the mouse.
        double price = chart.projection().price(180);
        double span = chart.projection().price(60) - chart.projection().price(300);
        wheel(canvas, 400, 180, 40, Key.ALT);
        assertEquals(shown, chart.visibleCandles().size(), "Alt leaves the time axis alone");
        assertEquals(first, chart.firstVisible());
        assertEquals(price, chart.projection().price(180), 1e-6, "price under the mouse stays");
        assertTrue(chart.projection().price(60) - chart.projection().price(300) < span, "price axis zoomed in");
        assertFalse(chart.priceAutomatic());

        // Shift: sideways, no zoom; reported as a horizontal movement by most systems.
        double top = chart.projection().price(60);
        wheelSideways(canvas, 400, 180, 40);
        assertEquals(shown, chart.visibleCandles().size(), "Shift does not zoom");
        assertTrue(chart.firstVisible() < first, "wheel up shows earlier candles");
        assertEquals(top, chart.projection().price(60), 1e-9, "price axis untouched");
        wheel(canvas, 400, 180, -40, Key.SHIFT);
        assertEquals(first, chart.firstVisible(), "and back with the vertical report");

        // Ctrl: both axes around the point under the mouse.
        chart.setPriceAutomatic(true);
        chart.layout();
        int under = under(chart, 400);
        price = chart.projection().price(180);
        span = chart.projection().price(60) - chart.projection().price(300);
        wheel(canvas, 400, 180, 40, Key.CTRL);
        assertEquals(under, under(chart, 400), "candle under the mouse stays");
        assertEquals(price, chart.projection().price(180), 1e-6, "price under the mouse stays");
        assertTrue(chart.visibleCandles().size() < shown, "time axis zoomed in");
        assertTrue(chart.projection().price(60) - chart.projection().price(300) < span, "price axis zoomed in");

        // The wheel over the price axis zooms that axis only.
        shown = chart.visibleCandles().size();
        wheel(canvas, 860, 180, -40, Key.NONE);
        assertEquals(shown, chart.visibleCandles().size());

        // Back to where it started: double click.
        Event.fireEvent(canvas, new MouseEvent(MouseEvent.MOUSE_CLICKED, 400, 200, 400, 200, MouseButton.PRIMARY, 2,
                false, false, false, false, false, false, false, false, false, false, null));
        assertTrue(chart.priceAutomatic(), "double click returns to the automatic price axis");
        assertEquals(first, chart.firstVisible(), "and to the latest candles");
        assertEquals(ChartViewport.DEFAULT_VISIBLE, chart.visibleCandles().size());
    }

    private static void priceAxisIsTakenOverOnlyOnPurpose() {
        CandleChart chart = chart(300);
        Node canvas = chart.getChildrenUnmodifiable().get(0);
        Node button = chart.getChildrenUnmodifiable().get(3);
        assertTrue(button.isVisible(), "the switch for the automatic price axis is shown");
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 860, 200, false);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 860, 240, false);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 860, 240, false);
        assertFalse(chart.priceAutomatic(), "dragging the price axis takes it over");
        // Now, and only now, a plot drag moves prices as well.
        double before = chart.projection().price(100);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 400, 200, false);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 400, 240, false);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 400, 240, false);
        assertNotEquals(before, chart.projection().price(100));
        click(button, 4, 4);
        assertTrue(chart.priceAutomatic(), "the switch gives the price axis back");
        click(button, 4, 4);
        assertFalse(chart.priceAutomatic(), "and holds the range shown");
        Event.fireEvent(canvas, new MouseEvent(MouseEvent.MOUSE_CLICKED, 860, 200, 860, 200, MouseButton.PRIMARY, 2,
                false, false, false, false, false, false, false, false, false, false, null));
        assertTrue(chart.priceAutomatic(), "double click on the price axis as well");
        assertFalse(chart.printCopy().getChildrenUnmodifiable().get(3).isVisible(), "no switch on a printout");
        for (boolean dark : new boolean[] {false, true}) {
            chart.setDark(dark);
            chart.setPriceAutomatic(dark);
            wheel(canvas, 200, 200, -40, Key.NONE);
            chart.applyCss();
            chart.layout();
            java.io.File directory = new java.io.File("build/chart-preview");
            assertTrue(directory.isDirectory() || directory.mkdirs());
            javafx.scene.image.WritableImage image = chart.snapshot(null, null);
            java.awt.image.BufferedImage buffered = new java.awt.image.BufferedImage((int) image.getWidth(),
                    (int) image.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < buffered.getHeight(); y++) {
                for (int x = 0; x < buffered.getWidth(); x++) buffered.setRGB(x, y, image.getPixelReader().getArgb(x, y));
            }
            try {
                javax.imageio.ImageIO.write(buffered, "png", new java.io.File(directory, "wheel-" + (dark ? "dark" : "metal") + ".png"));
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }

    private static CandleChart chart(int candles) {
        CandleChart chart = new CandleChart();
        chart.setPeriod(AggregationPeriod.ONE_MINUTE);
        chart.setStyle(ChartStyle.CANDLESTICK);
        chart.setCandles(series(candles));
        Stage stage = new Stage();
        stage.setScene(new Scene(chart, 900, 520));
        stage.show();
        chart.layout();
        return chart;
    }

    /** Index of the candle whose slot lies under {@code x}; beyond the series for an empty slot. */
    private static int under(CandleChart chart, double x) {
        chart.layout();
        return (int) Math.floor(chart.projection().indexOfX(x) + 0.5);
    }

    private static void wheel(Node target, double x, double y, double delta, Key key) {
        target.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, x, y, x, y, key == Key.SHIFT, key == Key.CTRL,
                key == Key.ALT, false, false, false, 0, delta, 0, delta, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
        ((CandleChart) target.getParent()).layout();
    }

    private static void wheelSideways(Node target, double x, double y, double delta) {
        target.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, x, y, x, y, true, false, false, false, false, false,
                delta, 0, delta, 0, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
        ((CandleChart) target.getParent()).layout();
    }

    private static void click(Node target, double x, double y) {
        mouse(target, MouseEvent.MOUSE_PRESSED, x, y, false);
        mouse(target, MouseEvent.MOUSE_RELEASED, x, y, false);
        mouse(target, MouseEvent.MOUSE_CLICKED, x, y, false);
    }

    private static void mouse(Node target, javafx.event.EventType<MouseEvent> type, double x, double y, boolean control) {
        boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
        Event.fireEvent(target, new MouseEvent(type, x, y, x, y, MouseButton.PRIMARY, 1,
                false, control, false, false, down, false, false, false, false, false, null));
        if (target.getParent() instanceof CandleChart chart) chart.layout();
    }

    private static List<Candle> series(int count) {
        java.util.Random random = new java.util.Random(7);
        List<Candle> candles = new ArrayList<>();
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneId.of("Europe/Berlin"));
        double price = 18_000;
        for (int i = 0; i < count; i++) {
            double open = price;
            double close = open + random.nextGaussian() * 10;
            candles.add(new Candle(start.plusMinutes(i).toInstant(), decimal(open), decimal(Math.max(open, close) + 4),
                    decimal(Math.min(open, close) - 4), decimal(close), decimal(1_000 + random.nextInt(9_000))));
            price = close;
        }
        return candles;
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
