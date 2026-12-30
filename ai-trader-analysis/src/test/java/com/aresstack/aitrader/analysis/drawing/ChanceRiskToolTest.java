package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.analysis.drawing.ChanceRiskTool.Box;
import com.aresstack.aitrader.analysis.drawing.ChanceRiskTool.Levels;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Role;
import com.aresstack.aitrader.analysis.drawing.DrawingTool.Edge;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Drawing a purchase with entry, stop and target: what one press makes of it, and what each of its edges changes. */
class ChanceRiskToolTest {
    /** Ten pixels are one euro, ten pixels one candle: 80 of them from 90 to 130. */
    private static final double EURO = 10, CANDLE = 10;

    private final DrawingTools tools = DrawingTools.standard();
    private final DrawingEditing editing = new DrawingEditing(tools);
    private final DrawingTool tool = tools.find(ChanceRiskTool.ID).orElseThrow();
    private final LinearChartProjection chart = DrawingFixtures.projection(waves(80), AggregationPeriod.FIVE_MINUTES);

    /** Up and down by three euros around 110. */
    private static List<Candle> waves(int count) {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < count; i++) candles.add(DrawingFixtures.candle(DrawingFixtures.DAY_ONE.plusSeconds(300L * i), 110 + 3 * Math.sin(i / 4.0)));
        return candles;
    }

    private Drawing press(double x, double y) {
        return finished(point(x, y));
    }

    private Drawing drag(double x, double y, double toX, double toY) {
        return finished(point(x, y), point(toX, toY));
    }

    private Drawing finished(ChartPoint... points) {
        return tool.finish(Drawing.create(ChanceRiskTool.ID, List.of(points), DrawingStyle.DEFAULT), chart);
    }

    private ChartPoint point(double x, double y) {
        return chart.point(x, y);
    }

    private static Levels levels(Drawing drawing) {
        return ChanceRiskTool.levels(drawing).orElseThrow();
    }

    private Box box(Drawing drawing) {
        return ChanceRiskTool.box(drawing, chart).orElseThrow();
    }

    // ---- making it ----

    @Test void draggedDownTheMouseEndsAtTheStop() {
        Levels drawn = levels(drag(200, 200, 420, 260));
        assertEquals(new Levels(110, 104, 125), drawn);
        assertEquals(2.5, drawn.chancePerRisk(), 1e-9);
    }

    @Test void draggedUpTheMouseEndsAtTheTarget() {
        assertEquals(new Levels(110, 106, 120), levels(drag(200, 200, 420, 100)));
    }

    @Test void theDragDrawsTheWidthToo() {
        Box wide = box(drag(200, 200, 420, 260));
        assertEquals(200, wide.left(), 1e-6);
        assertEquals(420, wide.right(), 1e-6);
        Box backwards = box(drag(420, 200, 200, 260));
        assertEquals(200, backwards.left(), 1e-6);
        assertEquals(420, backwards.right(), 1e-6);
        Box straightDown = box(drag(200, 200, 205, 260));
        assertEquals(200, straightDown.left(), 1e-6);
        assertEquals(0.26 * 800, straightDown.right() - straightDown.left(), 1e-6, "the usual width");
    }

    @Test void aClickTakesStopAndTargetFromTheCandlesOnScreen() {
        // The waves reach down to 106 and up to 114 with their wicks.
        Levels clicked = levels(press(500, 200));
        assertEquals(110, clicked.entry());
        assertTrue(clicked.stop() < 106 && clicked.stop() > 102, "below the lows: " + clicked);
        assertTrue(clicked.target() > 114 && clicked.target() <= 130, "beyond the highs and still on screen: " + clicked);
        assertTrue(clicked.chancePerRisk() >= 1.99, clicked.toString());
        assertEquals(500, box(press(500, 200)).left(), 1e-6);
    }

    @Test void aClickAtTheVeryRightStillGivesAWholeBox() {
        Box box = box(press(795, 200));
        assertTrue(box.right() < 800 && box.left() > 550, box.toString());
        assertEquals(0.26 * 800, box.right() - box.left(), 1e-6);
    }

    @Test void inAnEmptyPieceOfHistoryTheClickStillWorks() {
        Levels early = levels(press(20, 200));
        assertEquals(106, early.stop(), 1e-9, "a tenth of the picture");
        assertEquals(120, early.target(), 1e-9);
    }

    @Test void everyPriceIsARoundOne() {
        Levels drawn = levels(drag(200, 203.3, 420, 261.7));
        for (double price : new double[] {drawn.entry(), drawn.stop(), drawn.target()}) assertEquals(price, Math.round(price * 10) / 10.0, 1e-9, drawn.toString());
    }

    @Test void threePointsMayComeInAnyOrder() {
        Drawing drawn = finished(point(500, 100), point(200, 260), point(300, 200));
        assertEquals(new Levels(110, 104, 120), levels(drawn));
        assertEquals(200, box(drawn).left(), 1e-6);
        assertEquals(500, box(drawn).right(), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> finished(point(200, 200), point(300, 200), point(400, 100)));
    }

    @Test void whileTheMouseDrawsTheBoxIsAlreadyThere() {
        Drawing begun = Drawing.create(ChanceRiskTool.ID, List.of(point(200, 200), point(420, 260)), DrawingStyle.DEFAULT);
        assertEquals(new Levels(110, 104, 125), levels(ChanceRiskTool.whole(begun, chart)));
        assertEquals(5, tool.shapes(begun, chart).size());
        assertEquals(List.of(Role.TARGET, Role.STOP), tool.shapes(begun, chart).stream().filter(DrawingShape.Zone.class::isInstance)
                .map(shape -> ((DrawingShape.Zone) shape).role()).toList());
    }

    // ---- changing it ----

    @Test void eachPriceMovesAlone() {
        Drawing drawn = drag(200, 200, 420, 260);
        assertEquals(new Levels(110, 102, 125), levels(byEdge(drawn, ChanceRiskTool.STOP, false, 0, 20)));
        assertEquals(new Levels(110, 104, 128), levels(byEdge(drawn, ChanceRiskTool.TARGET, false, 0, -30)));
        assertEquals(new Levels(112, 104, 125), levels(byEdge(drawn, ChanceRiskTool.ENTRY, false, 0, -20)));
        // Sideways the mouse may go wherever it likes meanwhile.
        assertEquals(box(drawn).right(), box(byEdge(drawn, ChanceRiskTool.STOP, false, 300, 20)).right(), 1e-6);
    }

    @Test void noPricePassesTheNextOne() {
        Drawing drawn = drag(200, 200, 420, 260);
        Levels stop = levels(byEdge(drawn, ChanceRiskTool.STOP, false, 0, -200));
        assertTrue(stop.stop() < stop.entry() && stop.stop() > 109, stop.toString());
        Levels target = levels(byEdge(drawn, ChanceRiskTool.TARGET, false, 0, 300));
        assertTrue(target.target() > target.entry() && target.target() < 111, target.toString());
        Levels up = levels(byEdge(drawn, ChanceRiskTool.ENTRY, false, 0, -300)), down = levels(byEdge(drawn, ChanceRiskTool.ENTRY, false, 0, 300));
        assertTrue(up.entry() < 125 && up.entry() > 124, up.toString());
        assertTrue(down.entry() > 104 && down.entry() < 105, down.toString());
    }

    @Test void bothEndsChangeTheTimeOnly() {
        Drawing drawn = drag(200, 200, 420, 260);
        Drawing longer = byEdge(drawn, ChanceRiskTool.STOP, true, 100, 55);
        assertEquals(levels(drawn), levels(longer));
        assertEquals(520, box(longer).right(), 1e-6);
        assertEquals(200, box(longer).left(), 1e-6);
        assertEquals(longer.anchor(ChanceRiskTool.STOP).time(), longer.anchor(ChanceRiskTool.TARGET).time());
        Drawing later = byEdge(drawn, ChanceRiskTool.ENTRY, true, 50, 0);
        assertEquals(250, box(later).left(), 1e-6);
        assertEquals(420, box(later).right(), 1e-6);
        // Neither passes the other.
        assertTrue(box(byEdge(drawn, ChanceRiskTool.STOP, true, -400, 0)).right() > 200);
        assertTrue(box(byEdge(drawn, ChanceRiskTool.ENTRY, true, 400, 0)).left() < 420);
    }

    @Test void theHandlesMovePriceAndTimeTogether() {
        Drawing drawn = drag(200, 200, 420, 260);
        Drawing moved = editing.moveHandle(drawn, ChanceRiskTool.TARGET, 480, 80, chart);
        assertEquals(new Levels(110, 104, 122), levels(moved));
        assertEquals(480, box(moved).right(), 1e-6);
    }

    @Test void theBoxKeepsItsShapeWhenItIsMoved() {
        Drawing drawn = drag(200, 200, 420, 260);
        Drawing moved = editing.move(drawn, 5 * CANDLE, -4 * EURO, chart);
        assertEquals(new Levels(114, 108, 129), levels(moved));
        assertEquals(250, box(moved).left(), 1e-6);
        assertEquals(470, box(moved).right(), 1e-6);
        assertEquals(drawn.id(), moved.id());
        assertEquals(drawn.anchors(), editing.move(drawn, 0, 0, chart).anchors());
    }

    @Test void theWidthIsHowLongTheTradeIsToLast() {
        Drawing drawn = drag(chart.xOfIndex(20), 200, chart.xOfIndex(44), 260);
        ChanceRiskTool.Span span = ChanceRiskTool.span(drawn);
        assertEquals(DrawingFixtures.DAY_ONE.plusSeconds(20 * 300), span.from());
        assertEquals(DrawingFixtures.DAY_ONE.plusSeconds(44 * 300), span.to());
    }

    private Drawing byEdge(Drawing drawing, int anchor, boolean sideways, double dx, double dy) {
        return editing.moveEdge(drawing, new Edge(anchor, sideways), dx, dy, chart);
    }

    // ---- finding it with the mouse ----

    @Test void anEdgeIsFoundWithoutSelectingTheBoxFirst() {
        Drawing drawn = drag(200, 200, 420, 260);
        DrawingHitTest hits = new DrawingHitTest(tools);
        assertEquals(new Edge(ChanceRiskTool.STOP, false), hits.at(List.of(drawn), null, chart, 300, 262).orElseThrow().edge());
        assertEquals(new Edge(ChanceRiskTool.TARGET, false), hits.at(List.of(drawn), null, chart, 300, 48).orElseThrow().edge());
        assertEquals(new Edge(ChanceRiskTool.ENTRY, false), hits.at(List.of(drawn), null, chart, 300, 201).orElseThrow().edge());
        assertEquals(new Edge(ChanceRiskTool.STOP, true), hits.at(List.of(drawn), null, chart, 421, 230).orElseThrow().edge());
        assertEquals(new Edge(ChanceRiskTool.ENTRY, true), hits.at(List.of(drawn), null, chart, 199, 120).orElseThrow().edge());
        DrawingHitTest.Hit inside = hits.at(List.of(drawn), null, chart, 300, 120).orElseThrow();
        assertFalse(inside.onHandle());
        assertNull(inside.edge());
        assertTrue(hits.at(List.of(drawn), null, chart, 300, 300).isEmpty());
        // Once it is selected its corners come first, they move price and time.
        DrawingHitTest.Hit corner = hits.at(List.of(drawn), drawn.id(), chart, 420, 260).orElseThrow();
        assertEquals(ChanceRiskTool.STOP, corner.handle());
        assertNull(corner.edge());
    }

    @Test void theAreaAroundItIsKnown() {
        double[] around = DrawingShape.around(tool.shapes(drag(200, 200, 420, 260), chart)).orElseThrow();
        assertEquals(200, around[0], 1e-6);
        assertEquals(50, around[1], 1e-6);
        assertEquals(420, around[2], 1e-6);
        assertEquals(260, around[3], 1e-6);
        assertTrue(DrawingShape.around(List.of()).isEmpty());
    }

    // ---- what makes no sense ----

    @Test void aDrawingWithoutRisingPricesHasNoBox() {
        Instant start = DrawingFixtures.DAY_ONE, end = start.plusSeconds(3000);
        Drawing falling = Drawing.create(ChanceRiskTool.ID, List.of(new ChartPoint(start, 110), new ChartPoint(end, 115), new ChartPoint(end, 100)), DrawingStyle.DEFAULT);
        assertTrue(ChanceRiskTool.levels(falling).isEmpty());
        assertEquals(List.of(), tool.shapes(falling, chart));
        assertNull(tool.edge(falling, 100, 200, chart));
        assertSame(falling, tool.moveAnchor(falling, 1, 100, 100, chart));
        Drawing line = Drawing.create(TrendLineTool.ID, List.of(new ChartPoint(start, 110), new ChartPoint(end, 115)), DrawingStyle.DEFAULT);
        assertTrue(ChanceRiskTool.levels(line).isEmpty());
    }

    // ---- round prices ----

    @Test void pricesAreAsFineAsThePictureTellsApart() {
        assertEquals("110.20", PriceSteps.round(110.237, 0.1, 2).toPlainString());
        assertEquals("110.25", PriceSteps.round(110.237, 0.03, 2).toPlainString());
        assertEquals("110.24", PriceSteps.round(110.237, 0.004, 2).toPlainString());
        assertEquals("1.0832", PriceSteps.round(1.08317, 0.00004, 4).toPlainString());
        assertEquals("24650.00", PriceSteps.round(24_661, 40, 2).toPlainString());
        assertTrue(PriceSteps.round(0.001, 0.1, 2).compareTo(BigDecimal.ZERO) > 0);
    }
}
