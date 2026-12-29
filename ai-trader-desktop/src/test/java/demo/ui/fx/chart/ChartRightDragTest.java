package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.HorizontalLineTool;
import com.aresstack.aitrader.analysis.drawing.TrendLineTool;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartStyle;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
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
 * The right mouse button moves the chart, also while a drawing tool is chosen; a right click
 * without movement still opens the menus, a drag never does.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartRightDragTest {

    @Test void rightButtonMovesTheChartAndKeepsItsMenus() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            onFx(() -> {
                movesLikeTheLeftButton();
                movesWithADrawingToolChosen();
                keepsADrawingUnderConstruction();
                menuOnlyWithoutMovement(false);
                menuOnlyWithoutMovement(true);
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    private static void movesLikeTheLeftButton() {
        CandleChart left = chart();
        CandleChart right = chart();
        dragBy(canvas(left), MouseButton.PRIMARY, 400, 200, 130, 45);
        dragBy(canvas(right), MouseButton.SECONDARY, 400, 200, 130, 45);
        left.layout();
        right.layout();
        assertNotEquals(under(chart(), 400), under(right, 400), "the right button moved the time axis");
        assertEquals(under(left, 400), under(right, 400), "same candles as with the left button");
        assertEquals(left.projection().price(200), right.projection().price(200), 1e-9, "same prices as with the left button");
    }

    private static void movesWithADrawingToolChosen() {
        CandleChart plain = chart();
        CandleChart drawing = chart();
        DrawingLayer layer = drawing.drawings();
        layer.setActiveTool(layer.tools().find(HorizontalLineTool.ID).orElseThrow());
        dragBy(canvas(plain), MouseButton.SECONDARY, 400, 200, -90, 30);
        dragBy(canvas(drawing), MouseButton.SECONDARY, 400, 200, -90, 30);
        plain.layout();
        drawing.layout();
        assertEquals(under(plain, 400), under(drawing, 400), "moves with a tool chosen");
        assertEquals(plain.projection().price(200), drawing.projection().price(200), 1e-9);
        assertTrue(layer.drawingMode(), "the tool stays chosen");
        assertTrue(layer.drawings().isEmpty(), "the right button draws nothing");
        // The left button still draws.
        mouse(canvas(drawing), MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 300, 180);
        mouse(canvas(drawing), MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 300, 180);
        assertEquals(1, layer.drawings().size(), "the left button draws as before");
    }

    private static void keepsADrawingUnderConstruction() {
        CandleChart chart = chart();
        DrawingLayer layer = chart.drawings();
        layer.setActiveTool(layer.tools().find(TrendLineTool.ID).orElseThrow());
        Node canvas = canvas(chart);
        // First point by click, the second one floats.
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 300, 180);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 300, 180);
        mouse(canvas, MouseEvent.MOUSE_MOVED, MouseButton.NONE, 340, 190);
        int before = under(chart, 400);
        dragBy(canvas, MouseButton.SECONDARY, 400, 200, 150, 0);
        chart.layout();
        assertNotEquals(before, under(chart, 400), "moved in between");
        assertTrue(layer.drawings().isEmpty(), "not finished by the move");
        mouse(canvas, MouseEvent.MOUSE_MOVED, MouseButton.NONE, 500, 220);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 500, 220);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 500, 220);
        assertEquals(1, layer.drawings().size(), "the second click finishes the line begun before the move");
    }

    /** The system asks for the menu at the press (Linux, macOS) or after the release (Windows). */
    private static void menuOnlyWithoutMovement(boolean systemAsksAtRelease) {
        CandleChart chart = chart();
        DrawingLayer layer = chart.drawings();
        Node canvas = canvas(chart);
        layer.setActiveTool(layer.tools().find(HorizontalLineTool.ID).orElseThrow());
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.PRIMARY, 300, 180);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.PRIMARY, 300, 180);
        layer.setActiveTool(null);
        chart.layout();
        int[] menus = {0};
        chart.setOnDrawingMenu((x, y) -> menus[0]++);

        // Click on the line: one menu, however the system asks.
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.SECONDARY, 500, 180);
        if (!systemAsksAtRelease) menu(canvas, 500, 180, false);
        assertEquals(0, menus[0], "nothing opens while the button is down");
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.SECONDARY, 501, 181);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.SECONDARY, 501, 181);
        if (systemAsksAtRelease) menu(canvas, 501, 181, false);
        assertEquals(1, menus[0], "a right click opens the menu once");

        // Drag that starts and ends on the line: no menu.
        chart.layout();
        mouse(canvas, MouseEvent.MOUSE_PRESSED, MouseButton.SECONDARY, 500, 180);
        if (!systemAsksAtRelease) menu(canvas, 500, 180, false);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, MouseButton.SECONDARY, 560, 180);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, MouseButton.SECONDARY, 560, 180);
        if (systemAsksAtRelease) menu(canvas, 560, 180, false);
        assertEquals(1, menus[0], "a drag opens no menu");

        // The menu key is not a mouse gesture.
        menu(canvas, 500, 180, true);
        assertEquals(2, menus[0], "the keyboard still opens the menu");
    }

    private static void dragBy(Node canvas, MouseButton button, double x, double y, double dx, double dy) {
        mouse(canvas, MouseEvent.MOUSE_PRESSED, button, x, y);
        for (int step = 1; step <= 10; step++) {
            mouse(canvas, MouseEvent.MOUSE_DRAGGED, button, x + dx * step / 10, y + dy * step / 10);
        }
        mouse(canvas, MouseEvent.MOUSE_RELEASED, button, x + dx, y + dy);
    }

    private static void mouse(Node target, EventType<MouseEvent> type, MouseButton button, double x, double y) {
        boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
        Event.fireEvent(target, new MouseEvent(type, x, y, x, y, button, 1, false, false, false, false,
                down && button == MouseButton.PRIMARY, false, down && button == MouseButton.SECONDARY,
                false, false, type != MouseEvent.MOUSE_DRAGGED, null));
    }

    private static void menu(Node target, double x, double y, boolean keyboard) {
        Event.fireEvent(target, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, x, y, x, y, keyboard, null));
    }

    private static Node canvas(CandleChart chart) {
        return chart.getChildrenUnmodifiable().get(0);
    }

    private static CandleChart chart() {
        CandleChart chart = new CandleChart();
        chart.setPeriod(AggregationPeriod.ONE_MINUTE);
        chart.setStyle(ChartStyle.CANDLESTICK);
        chart.setCandles(series(300));
        Stage stage = new Stage();
        stage.setScene(new Scene(chart, 900, 520));
        stage.show();
        chart.layout();
        return chart;
    }

    private static int under(CandleChart chart, double x) {
        chart.layout();
        return (int) Math.floor(chart.projection().indexOfX(x) + 0.5);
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
