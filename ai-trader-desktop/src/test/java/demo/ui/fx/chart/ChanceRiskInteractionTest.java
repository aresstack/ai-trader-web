package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.drawing.ChanceRiskTool;
import com.aresstack.aitrader.analysis.drawing.ChanceRiskTool.Levels;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartStyle;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A trade drawn with the mouse: one press makes all of it, each edge moves alone, and a card stands beside it without covering it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChanceRiskInteractionTest {
    /** Stands in for the card that says what the trade comes to. */
    private static final class Card implements CandleChart.Companion {
        private final Region card = new Region();
        private Drawing followed;
        private double room;

        private Card() {
            card.setMinSize(236, 190);
            card.setPrefSize(236, 190);
            card.setMaxSize(236, 190);
            card.setStyle("-fx-background-color: #f4e3c2;");
        }

        @Override public Region card() {
            return card;
        }

        @Override public boolean follow(Drawing drawing) {
            followed = drawing;
            return drawing != null && ChanceRiskTool.levels(drawing).isPresent();
        }

        @Override public void room(double height) {
            room = height;
            card.setPrefHeight(height < 190 ? 100 : 190);
            card.setMinHeight(height < 190 ? 100 : 190);
        }

        @Override public String words() {
            return "Karte";
        }
    }

    private final Card card = new Card();

    @Test void aTradeIsDrawnChangedAndGone() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            onFx(() -> {
                oneClickMakesTheWholeTrade();
                theCardGoesAlongWhileTheMouseDraws();
                anEdgeMovesOnItsOwn();
                takenInTheMiddleAllOfItMoves();
                underTheMouseItNamesItsPrices();
                theCardNeverCoversTheTrade();
                aLowChartGetsAShortCard();
                escapeAndDeleteTakeItAway();
                fromTheMenuItBeginsAtThePlaceClicked();
                anAdvisorCanBringItIntoView();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    private void oneClickMakesTheWholeTrade() {
        CandleChart chart = chart(1000, 560);
        Node canvas = canvas(chart);
        take(chart);
        mouse(canvas, MouseEvent.MOUSE_MOVED, 300, 220);
        assertEquals(Cursor.CROSSHAIR, canvas.getCursor());
        double price = chart.priceAt(220);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 300, 220);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 300, 220);
        chart.layout();
        Drawing drawn = chart.drawings().drawings().getFirst();
        assertEquals(1, chart.drawings().drawings().size());
        assertEquals(price, levels(drawn).entry(), 0.06);
        assertTrue(levels(drawn).chancePerRisk() > 1.5, levels(drawn).toString());
        assertNull(chart.drawings().activeTool(), "whoever has drawn one goes on with this one");
        assertEquals(drawn.id(), chart.drawings().selected().orElseThrow().id());
        assertTrue(card.card.isVisible());
        assertEquals("Karte", chart.companionWords(drawn));
        beside(chart, drawn);
        for (boolean dark : new boolean[] {false, true}) {
            chart.setDark(dark);
            chart.layout();
            UiPreview.write(chart, "chance-risk-" + (dark ? "dark" : "light") + ".png");
        }
    }

    private void theCardGoesAlongWhileTheMouseDraws() {
        CandleChart chart = chart(1000, 560);
        Node canvas = canvas(chart);
        take(chart);
        double stop = chart.priceAt(280);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 250, 220);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 330, 250);
        chart.layout();
        assertTrue(chart.drawings().drawings().isEmpty(), "nothing is kept on the way");
        assertTrue(card.card.isVisible());
        Levels first = levels(card.followed);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 470, 280);
        chart.layout();
        Levels second = levels(card.followed);
        assertTrue(second.stop() < first.stop() && second.target() > first.target() && second.entry() == first.entry(), first + " " + second);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 470, 280);
        chart.layout();
        Drawing drawn = chart.drawings().drawings().getFirst();
        assertEquals(second, levels(drawn), "it stays as it was seen last");
        assertEquals(stop, levels(drawn).stop(), 0.06);
        assertEquals(470, chart.projection().x(drawn.anchor(ChanceRiskTool.STOP)), 1);
    }

    private void anEdgeMovesOnItsOwn() {
        CandleChart chart = chart(1000, 560);
        Node canvas = canvas(chart);
        Drawing drawn = draw(chart, 300, 220, 460, 270);
        // Not selected: an edge can be taken at once.
        chart.drawings().select(null);
        chart.refresh();
        chart.layout();
        int first = under(chart, 600);
        double y = chart.projection().y(levels(drawn).stop());
        mouse(canvas, MouseEvent.MOUSE_MOVED, 380, y + 1);
        assertEquals(Cursor.V_RESIZE, canvas.getCursor());
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 380, y + 1);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 420, y + 21);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 420, y + 21);
        chart.layout();
        Drawing lower = chart.drawings().drawings().getFirst();
        assertEquals(levels(drawn).entry(), levels(lower).entry());
        assertEquals(levels(drawn).target(), levels(lower).target());
        assertEquals(y + 20, chart.projection().y(levels(lower).stop()), 1.5);
        assertEquals(drawn.anchor(ChanceRiskTool.STOP).time(), lower.anchor(ChanceRiskTool.STOP).time(), "sideways it does not follow");

        double right = chart.projection().x(lower.anchor(ChanceRiskTool.STOP)), inside = chart.projection().y(levels(lower).target()) / 2 + chart.projection().y(levels(lower).entry()) / 2;
        mouse(canvas, MouseEvent.MOUSE_MOVED, right, inside);
        assertEquals(Cursor.H_RESIZE, canvas.getCursor());
        mouse(canvas, MouseEvent.MOUSE_PRESSED, right, inside);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, right + 90, inside + 30);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, right + 90, inside + 30);
        chart.layout();
        Drawing longer = chart.drawings().drawings().getFirst();
        assertEquals(levels(lower), levels(longer));
        assertEquals(right + 90, chart.projection().x(longer.anchor(ChanceRiskTool.TARGET)), 1);
        assertEquals(first, under(chart, 600), "the chart did not move with it");
    }

    private void takenInTheMiddleAllOfItMoves() {
        CandleChart chart = chart(1000, 560);
        Node canvas = canvas(chart);
        Drawing drawn = draw(chart, 300, 220, 460, 270);
        double y = chart.projection().y(levels(drawn).entry()) + 15;
        mouse(canvas, MouseEvent.MOUSE_MOVED, 380, y);
        assertEquals(Cursor.HAND, canvas.getCursor());
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 380, y);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 440, y - 25);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 440, y - 25);
        chart.layout();
        Drawing moved = chart.drawings().drawings().getFirst();
        double by = levels(moved).entry() - levels(drawn).entry();
        assertTrue(by > 0);
        assertEquals(levels(drawn).stop() + by, levels(moved).stop(), 1e-6);
        assertEquals(levels(drawn).target() + by, levels(moved).target(), 1e-6);
        assertEquals(chart.projection().x(drawn.anchor(0)) + 60, chart.projection().x(moved.anchor(0)), 1);
    }

    private void underTheMouseItNamesItsPrices() {
        CandleChart chart = chart(1000, 560);
        Node canvas = canvas(chart);
        Drawing drawn = draw(chart, 300, 220, 460, 270);
        assertEquals(3, chart.drawings().namedPrices(chart.projection()).size(), "in hand");
        assertEquals(6, chart.ownTags().size(), "a problem report covers its three tags and the prices on the axis");
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 800, 430);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 800, 430);
        mouse(canvas, MouseEvent.MOUSE_MOVED, 800, 430);
        chart.layout();
        assertTrue(chart.drawings().selected().isEmpty());
        assertFalse(card.card.isVisible(), "a click beside it puts it down, the card goes");
        assertEquals("", chart.companionWords(drawn));
        assertEquals(List.of(), chart.drawings().namedPrices(chart.projection()));
        assertEquals(List.of(), chart.ownTags());
        mouse(canvas, MouseEvent.MOUSE_MOVED, 380, 230);
        chart.layout();
        assertEquals(List.of(levels(drawn).entry(), levels(drawn).stop(), levels(drawn).target()), chart.drawings().namedPrices(chart.projection()));
        assertFalse(card.card.isVisible());
        mouse(canvas, MouseEvent.MOUSE_EXITED, 1010, 230);
        assertEquals(List.of(), chart.drawings().namedPrices(chart.projection()));
    }

    private void theCardNeverCoversTheTrade() {
        CandleChart chart = chart(1000, 560);
        for (double[] place : new double[][] {{60, 200, 160, 240}, {760, 200, 900, 240}, {120, 200, 870, 230}, {400, 330, 520, 360}, {420, 120, 540, 135}}) {
            Drawing drawn = draw(chart, place[0], place[1], place[2], place[3]);
            beside(chart, drawn);
            Event.fireEvent(chart, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DELETE, false, false, false, false));
            chart.layout();
            assertFalse(card.card.isVisible());
        }
        // Scrolled out of the picture the box takes its card along.
        Drawing drawn = draw(chart, 60, 200, 160, 240);
        chart.panCandles(-200);
        chart.layout();
        assertNull(chart.drawingArea(drawn.id()));
        assertFalse(card.card.isVisible());
        assertEquals(List.of(), chart.drawings().namedPrices(chart.projection()));
    }

    private void aLowChartGetsAShortCard() {
        CandleChart chart = chart(620, 200);
        draw(chart, 200, 60, 300, 80);
        assertTrue(card.room < 190, "the card hears how much room there is: " + card.room);
        assertTrue(card.card.isVisible());
        assertEquals(100, card.card.getHeight());
        assertTrue(card.card.getLayoutY() >= 0 && card.card.getLayoutY() + card.card.getHeight() <= 200, card.card.getBoundsInParent().toString());
        assertTrue(card.card.getLayoutX() >= 0 && card.card.getLayoutX() + card.card.getWidth() <= 620);
    }

    private void escapeAndDeleteTakeItAway() {
        CandleChart chart = chart(1000, 560);
        Node canvas = canvas(chart);
        take(chart);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 300, 220);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, 400, 260);
        chart.layout();
        assertTrue(card.card.isVisible());
        Event.fireEvent(chart, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
        mouse(canvas, MouseEvent.MOUSE_RELEASED, 400, 260);
        chart.layout();
        assertTrue(chart.drawings().drawings().isEmpty());
        assertFalse(card.card.isVisible());
        draw(chart, 300, 220, 400, 260);
        Event.fireEvent(chart, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DELETE, false, false, false, false));
        chart.layout();
        assertTrue(chart.drawings().drawings().isEmpty());
        assertFalse(card.card.isVisible());
    }

    private void fromTheMenuItBeginsAtThePlaceClicked() {
        CandleChart chart = chart(1000, 560);
        double before = chart.projection().price(chart.projection().top());
        int candle = under(chart, 350);
        // So far down that the stop lies below what is seen: the picture makes room for it.
        double low = chart.priceAt(chart.projection().bottom() - 3);
        chart.planFrom(candle, low);
        chart.layout();
        Drawing drawn = chart.drawings().selected().orElseThrow();
        assertEquals(low, levels(drawn).entry(), 0.06);
        assertEquals(candle, Math.round(chart.projection().index(drawn.anchor(0).time())));
        assertTrue(chart.projection().price(chart.projection().bottom()) < levels(drawn).stop());
        assertTrue(chart.projection().price(chart.projection().top()) >= before - 1e-6, "nothing that was seen goes");
        beside(chart, drawn);
    }

    private void anAdvisorCanBringItIntoView() {
        CandleChart chart = chart(1000, 560);
        Drawing drawn = draw(chart, 300, 220, 460, 270);
        chart.panCandles(-260);
        chart.layout();
        assertNull(chart.drawingArea(drawn.id()));
        chart.presentDrawing(drawn.id());
        chart.layout();
        Bounds area = chart.drawingArea(drawn.id());
        assertNotNull(area);
        assertEquals(drawn, chart.drawings().drawings().getFirst(), "it stays as it is");
        assertTrue(area.getMinX() > 0 && area.getMaxX() < 924 && area.getWidth() > 20, area.toString());
        assertNull(chart.drawingArea("another"));
    }

    // ---- helpers ----

    /** Beside the drawing and wholly in the picture. */
    private void beside(CandleChart chart, Drawing drawing) {
        Bounds area = chart.drawingArea(drawing.id()), at = card.card.getBoundsInParent();
        assertTrue(card.card.isVisible());
        assertFalse(at.intersects(area), at + " covers " + area);
        assertTrue(at.getMinX() >= 0 && at.getMinY() >= 0 && at.getMaxX() <= chart.projection().right() && at.getMaxY() <= chart.getHeight(), at.toString());
    }

    private static void take(CandleChart chart) {
        chart.drawings().setActiveTool(chart.drawings().tools().find(ChanceRiskTool.ID).orElseThrow());
    }

    private static Drawing draw(CandleChart chart, double x, double y, double toX, double toY) {
        Node canvas = canvas(chart);
        take(chart);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, x, y);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, (x + toX) / 2, (y + toY) / 2);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, toX, toY);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, toX, toY);
        chart.layout();
        return chart.drawings().selected().orElseThrow();
    }

    private static Levels levels(Drawing drawing) {
        return ChanceRiskTool.levels(drawing).orElseThrow();
    }

    private CandleChart chart(double width, double height) {
        CandleChart chart = new CandleChart();
        chart.setStyle(ChartStyle.CANDLESTICK);
        chart.setPeriod(AggregationPeriod.FIVE_MINUTES);
        chart.setCandles(candles(400));
        chart.setMinSize(0, 0);
        chart.setCompanion(card);
        Stage stage = new Stage();
        stage.setScene(new Scene(chart, width, height));
        chart.resize(width, height);
        chart.layout();
        return chart;
    }

    private static List<Candle> candles(int count) {
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneId.of("Europe/Berlin"));
        List<Candle> candles = new ArrayList<>();
        double before = 100;
        for (int i = 0; i < count; i++) {
            double open = before, close = 100 + 1.4 * Math.sin(i / 19.0) + 0.25 * Math.sin(i * 1.7);
            before = close;
            candles.add(new Candle(start.plusMinutes(5L * i).toInstant(), decimal(open), decimal(Math.max(open, close) + 0.1), decimal(Math.min(open, close) - 0.1),
                    decimal(close), new BigDecimal(1000 + i)));
        }
        return candles;
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static int under(CandleChart chart, double x) {
        return (int) Math.round(chart.projection().indexOfX(x));
    }

    private static Node canvas(CandleChart chart) {
        return chart.getChildrenUnmodifiable().getFirst();
    }

    private static void mouse(Node target, EventType<MouseEvent> type, double x, double y) {
        boolean moved = type == MouseEvent.MOUSE_MOVED || type == MouseEvent.MOUSE_EXITED;
        boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
        Event.fireEvent(target, new MouseEvent(type, x, y, x, y, moved ? MouseButton.NONE : MouseButton.PRIMARY, moved ? 0 : 1,
                false, false, false, false, down, false, false, false, false, false, null));
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        try {
            return task.get(60, TimeUnit.SECONDS);
        } catch (ExecutionException failure) {
            // With its own line, not the one that waited here.
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }
}
