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
        // The chart is freshly opened here: the very first wheel step must not touch the price axis.
        double top = chart.projection().price(60);
        double bottom = chart.projection().price(300);
        for (int i = 0; i < 12; i++) {
            wheel(canvas, x, 200, -40, Key.NONE);
            assertEquals(under, under(chart, x), candles + " candles, out step " + i + " at x=" + x);
            assertEquals(top, chart.projection().price(60), 1e-9, "price axis untouched, out step " + i);
            assertEquals(bottom, chart.projection().price(300), 1e-9, "price axis untouched, out step " + i);
        }
        for (int i = 0; i < 30; i++) {
            wheel(canvas, x, 200, 40, Key.NONE);
            assertEquals(under, under(chart, x), candles + " candles, in step " + i + " at x=" + x);
            assertEquals(top, chart.projection().price(60), 1e-9, "price axis untouched, in step " + i);
            assertEquals(bottom, chart.projection().price(300), 1e-9, "price axis untouched, in step " + i);
        }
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
        double top = chart.projection().price(60);
        double bottom = chart.projection().price(300);
        // Freshly opened: wheel, Shift and wheel, keys.
        wheel(canvas, 400, 200, 40, Key.NONE);
        wheel(canvas, 400, 200, -40, Key.SHIFT);
        wheelSideways(canvas, 400, 200, 80);
        Event.fireEvent(chart, new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "",
                javafx.scene.input.KeyCode.LEFT, false, false, false, false));
        chart.layout();
        assertEquals(top, chart.projection().price(60), 1e-9, "fresh chart: price axis untouched");
        assertEquals(bottom, chart.projection().price(300), 1e-9, "fresh chart: price axis untouched");
        // Clicks on both axes, as a user does without thinking, change nothing about that.
        click(canvas, 860, 200);
        click(canvas, 400, 510);
        int shown = chart.visibleCandles().size();
        wheel(canvas, 400, 200, 40, Key.NONE);
        assertTrue(chart.visibleCandles().size() < shown, "wheel zooms the time axis");
        assertEquals(top, chart.projection().price(60), 1e-9, "after clicks: price axis untouched");
        assertEquals(bottom, chart.projection().price(300), 1e-9, "after clicks: price axis untouched");

        // Dragging in a fresh chart: like a sheet of paper, in every direction, both spans stay.
        CandleChart fresh = chart(300);
        Node plot = fresh.getChildrenUnmodifiable().get(0);
        top = fresh.projection().price(60);
        bottom = fresh.projection().price(300);
        int first = fresh.firstVisible();
        int count = fresh.visibleCandles().size();
        mouse(plot, MouseEvent.MOUSE_PRESSED, 400, 200, false);
        mouse(plot, MouseEvent.MOUSE_DRAGGED, 460, 201, false);
        mouse(plot, MouseEvent.MOUSE_RELEASED, 460, 201, false);
        assertTrue(fresh.firstVisible() < first, "dragged sideways");
        assertEquals(count, fresh.visibleCandles().size(), "time span kept");
        assertEquals(top, fresh.projection().price(60), 1e-9, "level drag leaves the price axis");
        assertEquals(bottom, fresh.projection().price(300), 1e-9, "level drag leaves the price axis");

        fresh = chart(300);
        plot = fresh.getChildrenUnmodifiable().get(0);
        double grabbed = fresh.projection().price(200);
        mouse(plot, MouseEvent.MOUSE_PRESSED, 400, 200, false);
        mouse(plot, MouseEvent.MOUSE_DRAGGED, 400, 260, false);
        mouse(plot, MouseEvent.MOUSE_RELEASED, 400, 260, false);
        assertEquals(grabbed, fresh.projection().price(260), 1e-6, "fresh chart: the price follows the mouse downwards");
        assertEquals(top - bottom, fresh.projection().price(60) - fresh.projection().price(300), 1e-6, "price span kept");
        assertEquals(first, fresh.firstVisible(), "straight down moves nothing sideways");
        // After that not even the latest price brings the view back; only a double click or Home does.
        double moved = fresh.projection().price(60);
        List<Candle> jump = new ArrayList<>(series(300));
        Candle end = jump.get(299);
        BigDecimal high = end.close().add(BigDecimal.valueOf(900));
        jump.add(new Candle(end.time().plusSeconds(60), end.close(), high, end.close(), high, BigDecimal.ONE));
        fresh.setCandles(jump);
        fresh.layout();
        assertEquals(moved, fresh.projection().price(60), 1e-9, "a moved view stays where the user put it");

        // A double click fits once; the wheel after it leaves the price axis alone again.
        Event.fireEvent(canvas, new MouseEvent(MouseEvent.MOUSE_CLICKED, 400, 200, 400, 200, MouseButton.PRIMARY, 2,
                false, false, false, false, false, false, false, false, false, false, null));
        chart.layout();
        top = chart.projection().price(60);
        double low = chart.projection().price(300);
        for (int i = 0; i < 5; i++) wheel(canvas, 300, 200, -40, Key.NONE);
        for (int i = 0; i < 9; i++) wheel(canvas, 500, 200, 40, Key.NONE);
        assertEquals(top, chart.projection().price(60), 1e-9, "after a double click: price axis untouched");
        assertEquals(low, chart.projection().price(300), 1e-9, "after a double click: price axis untouched");

        // The latest price never leaves a held range; another series is fitted anew.
        List<Candle> more = new ArrayList<>(series(300));
        Candle last = more.get(299);
        BigDecimal far = last.close().add(BigDecimal.valueOf(500));
        more.add(new Candle(last.time().plusSeconds(60), last.close(), far, last.close(), far, BigDecimal.ONE));
        chart.resetView();
        chart.layout();
        wheel(canvas, 400, 200, -40, Key.NONE);
        chart.setCandles(more);
        chart.layout();
        assertTrue(chart.projection().price(42) > far.doubleValue(), "latest price stays in the picture");
        assertFalse(chart.priceAutomatic());
        // A renewed list with a later start is the same chart: what the user set up stays.
        double held = chart.projection().price(60);
        chart.setCandles(more.subList(100, 301));
        chart.layout();
        assertEquals(held, chart.projection().price(60), 1e-9, "a renewed history keeps the price axis");
        // Another instrument or range arrives after an empty list and is fitted anew.
        chart.setCandles(List.of());
        chart.setCandles(series(200));
        chart.layout();
        assertTrue(chart.priceAutomatic(), "another series is fitted anew");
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
        assertTrue(chart.getChildrenUnmodifiable().stream().noneMatch(node -> node instanceof javafx.scene.control.Label label
                && "A".equals(label.getText())), "no switch for the price axis inside the chart");
        double span = chart.projection().price(60) - chart.projection().price(300);
        click(canvas, 860, 200);
        assertEquals(span, chart.projection().price(60) - chart.projection().price(300), 1e-9, "a click on the price axis changes nothing");
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 860, 200, false);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 860, 240, false);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 860, 240, false);
        assertNotEquals(span, chart.projection().price(60) - chart.projection().price(300), 1e-6, "dragging the price axis scales it");
        Event.fireEvent(canvas, new MouseEvent(MouseEvent.MOUSE_CLICKED, 860, 200, 860, 200, MouseButton.PRIMARY, 2,
                false, false, false, false, false, false, false, false, false, false, null));
        chart.layout();
        assertEquals(span, chart.projection().price(60) - chart.projection().price(300), 1e-6, "double click on the price axis fits it again");
        for (boolean dark : new boolean[] {false, true}) {
            chart.setDark(dark);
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
