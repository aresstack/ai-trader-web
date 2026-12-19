package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingEditing;
import com.aresstack.aitrader.analysis.drawing.DrawingHitTest;
import com.aresstack.aitrader.analysis.drawing.DrawingScope;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Line;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.DrawingTools;
import com.aresstack.aitrader.analysis.drawing.InMemoryDrawingStore;
import com.aresstack.aitrader.analysis.drawing.LinearChartProjection;
import com.aresstack.aitrader.analysis.drawing.TradingTimeAxis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdvancedDrawingToolsTest {
    private static final double[] CLOSES = {100, 104, 102, 106, 108, 107, 111, 113, 112, 116};

    private final DrawingTools tools = AdvancedDrawingTools.complete();
    private final DrawingEditing editing = new DrawingEditing(tools);
    private final DrawingHitTest hitTest = new DrawingHitTest(tools);
    private final List<Candle> candles = candles();
    /** 10 candles of 80 px on an 800×400 plot, prices 90 (bottom) to 130 (top): 10 px per point. */
    private final LinearChartProjection projection = new LinearChartProjection(
            TradingTimeAxis.of(candles, AggregationPeriod.ONE_DAY), candles, 0, 800, 0, 400, 0, 80, 90, 130, null);

    private static List<Candle> candles() {
        List<Candle> list = new ArrayList<>();
        Instant start = Instant.parse("2026-03-02T00:00:00Z");
        for (int i = 0; i < CLOSES.length; i++) {
            BigDecimal close = BigDecimal.valueOf(CLOSES[i]);
            list.add(new Candle(start.plusSeconds(86_400L * i), close, close.add(BigDecimal.ONE),
                    close.subtract(BigDecimal.ONE), close, 1000));
        }
        return list;
    }

    private ChartPoint at(double index, double price) {
        return new ChartPoint(projection.time(index), price);
    }

    private Drawing draw(String tool, ChartPoint... anchors) {
        return Drawing.create(tool, List.of(anchors), DrawingStyle.DEFAULT);
    }

    private List<DrawingShape> shapes(Drawing drawing) {
        return tools.find(drawing.tool()).orElseThrow().shapes(drawing, projection);
    }

    private static <T extends DrawingShape> List<T> only(List<DrawingShape> shapes, Class<T> type) {
        return shapes.stream().filter(type::isInstance).map(type::cast).toList();
    }

    @Test void everyToolIsRegisteredOnceNextToTheBasicTools() {
        List<String> ids = tools.all().stream().map(DrawingTool::id).toList();
        assertEquals(ids.size(), ids.stream().distinct().count());
        assertTrue(ids.containsAll(List.of("trend-line", "trend-channel", "horizontal-line", "vertical-line", "rectangle")),
                "no regression of the basic tools");
        assertEquals(12, AdvancedDrawingTools.all().size());
        for (DrawingTool tool : AdvancedDrawingTools.all()) {
            assertTrue(List.of(AdvancedDrawingTools.ANALYSIS, AdvancedDrawingTools.SHAPES).contains(tool.group()));
            assertFalse(tool.label().isBlank());
            assertFalse(tool.icon().isBlank());
        }
    }

    @Test void retracementDrawsAHorizontalLineAtEveryLevel() {
        Drawing fib = draw(FibonacciRetracementTool.ID, at(1, 100), at(6, 120));
        List<Line> lines = only(shapes(fib), Line.class);
        assertTrue(lines.get(0).guide(), "swing line first");
        List<Line> levels = lines.subList(1, lines.size());
        assertEquals(7, levels.size());
        Line golden = levels.get(4);
        assertEquals(projection.y(100 + 20 * 0.618), golden.y1(), 1e-9);
        assertEquals(golden.y1(), golden.y2(), "levels are horizontal");
        assertEquals(projection.xOfIndex(1), golden.x1(), 1e-9);
        assertEquals(projection.xOfIndex(6), golden.x2(), 1e-9);
        assertTrue(only(shapes(fib), DrawingShape.Text.class).get(4).text().startsWith("61,8 %"));

        Drawing extended = FibonacciRetracementTool.EXTENSIONS.apply(fib, true).withAttribute("extend", "right");
        List<Line> extendedLines = only(shapes(extended), Line.class);
        assertEquals(11, extendedLines.size());
        assertEquals(projection.right(), extendedLines.get(10).x2());
        assertEquals(projection.y(100 + 20 * 4.236), extendedLines.get(10).y1(), 1e-9);
    }

    @Test void fanRaysRunThroughTheDivisionsToTheRightEdge() {
        Drawing fan = draw(FibonacciFanTool.ID, at(1, 100), at(5, 120));
        List<Line> rays = only(shapes(fan), Line.class).subList(1, 7);
        Line half = rays.get(2);
        assertEquals(projection.xOfIndex(1), half.x1(), 1e-9);
        assertEquals(projection.right(), half.x2(), 1e-9);
        double endIndex = projection.indexOfX(projection.right());
        assertEquals(projection.y(100 + 10.0 / 4 * (endIndex - 1)), half.y2(), 1e-9);
    }

    @Test void arcsAreHalfCirclesAroundTheEndOpeningTowardsTheStart() {
        Drawing arcs = draw(FibonacciArcTool.ID, at(1, 100), at(4, 116));
        Point a = new Point(projection.xOfIndex(1), projection.y(100));
        Point b = new Point(projection.xOfIndex(4), projection.y(116));
        double distance = Math.hypot(b.x() - a.x(), b.y() - a.y());
        List<DrawingShape.Polyline> curves = only(shapes(arcs), DrawingShape.Polyline.class);
        assertEquals(6, curves.size());
        DrawingShape.Polyline full = curves.get(5);
        for (Point p : full.points()) {
            assertEquals(distance, Math.hypot(p.x() - b.x(), p.y() - b.y()), 1e-6);
            assertTrue(p.y() >= b.y() - 1e-6, "after a rise the arcs open downwards");
        }
        assertTrue(DrawingHitTest.hits(full, b.x(), b.y() + distance));
    }

    @Test void timeZonesCountCandles() {
        Drawing zones = draw(FibonacciTimeZoneTool.ID, at(1, 110), at(2, 110));
        List<Line> lines = only(shapes(zones), Line.class).subList(1, only(shapes(zones), Line.class).size());
        List<Double> indices = lines.stream().map(line -> projection.indexOfX(line.x1())).toList();
        assertEquals(List.of(1.0, 2.0, 3.0, 4.0, 6.0, 9.0), indices.stream().map(i -> (double) Math.round(i)).toList(),
                "1 + 0, 1, 2, 3, 5, 8 candles; 13 is beyond the edge");
        assertEquals(projection.top(), lines.get(0).y1());
        assertEquals(projection.bottom(), lines.get(0).y2());
    }

    @Test void gannFanHasNineAnglesWithTheSecondAnchorOnOneByOne() {
        Drawing gann = draw(GannFanTool.ID, at(0, 100), at(2, 104));
        List<Line> rays = only(shapes(gann), Line.class);
        assertEquals(9, rays.size());
        Line oneByOne = rays.get(4);
        double yAtSecond = oneByOne.y1() + (oneByOne.y2() - oneByOne.y1())
                * (projection.xOfIndex(2) - oneByOne.x1()) / (oneByOne.x2() - oneByOne.x1());
        assertEquals(projection.y(104), yAtSecond, 1e-9);
        Line steepest = rays.get(8);
        assertEquals(projection.top(), steepest.y2(), 1e-9, "8x1 stops at the top edge");
        assertTrue(steepest.x2() < projection.right());
        assertEquals(List.of("1x8", "1x4", "1x3", "1x2", "1x1", "2x1", "3x1", "4x1", "8x1"),
                only(shapes(gann), DrawingShape.Text.class).stream().map(DrawingShape.Text::text).toList());
    }

    @Test void fansAboveTheVisiblePricesLeaveNoCaptions() {
        Drawing gann = draw(GannFanTool.ID, at(0, 150), at(2, 160));
        assertTrue(only(shapes(gann), DrawingShape.Text.class).isEmpty());
        assertTrue(hitTest.at(List.of(gann), null, projection, 790, 10).isEmpty(), "nothing catches clicks in the corner");
        Drawing fan = draw(FibonacciFanTool.ID, at(0, 140), at(3, 150));
        assertTrue(only(shapes(fan), DrawingShape.Text.class).isEmpty());
    }

    @Test void regressionChannelFitsTheClosesBetweenItsAnchors() {
        Drawing regression = draw(RegressionChannelTool.ID, at(0, 0), at(9, 0));
        List<Line> lines = only(shapes(regression), Line.class);
        Line upper = lines.get(0), lower = lines.get(1), middle = lines.get(2);
        for (int i = 0; i < CLOSES.length; i++) {
            double x = projection.xOfIndex(i);
            double y = projection.y(CLOSES[i]);
            double upperY = upper.y1() + (upper.y2() - upper.y1()) * (x - upper.x1()) / (upper.x2() - upper.x1());
            double lowerY = lower.y1() + (lower.y2() - lower.y1()) * (x - lower.x1()) / (lower.x2() - lower.x1());
            assertTrue(y >= upperY - 1e-6 && y <= lowerY + 1e-6, "close " + i + " inside the channel");
        }
        assertTrue(middle.y2() < middle.y1(), "rising prices, rising line");
        assertTrue(shapes(regression).get(0) instanceof DrawingShape.Area);

        List<Point> handles = tools.find(RegressionChannelTool.ID).orElseThrow().handles(regression, projection);
        assertEquals(middle.y1(), handles.get(0).y(), 1e-9, "handles sit on the regression line");

        Drawing narrow = RegressionChannelTool.TWO_SIGMA.apply(regression, true);
        assertFalse(RegressionChannelTool.TWO_SIGMA.isOn(RegressionChannelTool.TWO_SIGMA.apply(narrow, false)));
        Line narrowUpper = only(shapes(narrow), Line.class).get(0);
        double sigma = RegressionChannelTool.channel(regression, projection).orElseThrow().stdDeviation();
        assertEquals(2 * sigma * 10, middle.y1() - narrowUpper.y1(), 1e-6, "two standard deviations above the line");

        Drawing shorter = editing.moveHandle(regression, 1, projection.xOfIndex(4), 0, projection);
        assertEquals(4, Math.round(projection.index(shorter.anchor(1).time())));
        assertEquals(RegressionChannelTool.channel(shorter, projection).orElseThrow().valueAt(4),
                shorter.anchor(1).price(), 1e-9, "moved anchor snaps onto the new regression line");
    }

    @Test void regressionOutsideTheDataFallsBackToAGuide() {
        Drawing outside = draw(RegressionChannelTool.ID, at(20, 100), at(25, 110));
        List<DrawingShape> shapes = shapes(outside);
        assertEquals(1, shapes.size());
        assertTrue(((Line) shapes.get(0)).guide());
    }

    @Test void textAsksForItsTextAndShowsIt() {
        DrawingTool tool = tools.find(TextTool.ID).orElseThrow();
        assertEquals(TextTool.TEXT, tool.prompt().orElseThrow().key());
        Drawing note = draw(TextTool.ID, at(3, 110)).withAttribute(TextTool.TEXT, "Doppeltop");
        DrawingShape.Text text = (DrawingShape.Text) shapes(note).get(0);
        assertEquals("Doppeltop", text.text());
        assertEquals(projection.y(110), text.y(), 1e-9);
        assertTrue(hitTest.at(List.of(note), null, projection, text.x() + 10, text.y() - 5).isPresent());
    }

    @Test void arrowEndsInAFilledHeadAtTheSecondAnchor() {
        Drawing arrow = draw(ArrowTool.ID, at(1, 100), at(5, 100));
        List<DrawingShape> shapes = shapes(arrow);
        Line shaft = (Line) shapes.get(0);
        DrawingShape.Polyline head = (DrawingShape.Polyline) shapes.get(1);
        assertTrue(head.closed() && head.filled());
        assertEquals(new Point(projection.xOfIndex(5), projection.y(100)), head.points().get(0));
        assertEquals(projection.xOfIndex(5) - ArrowTool.HEAD_LENGTH, shaft.x2(), 1e-9);
        assertEquals(ArrowTool.HEAD_HALF_WIDTH * 2, Math.abs(head.points().get(1).y() - head.points().get(2).y()), 1e-9);
    }

    @Test void circleStaysRoundAndEllipseFitsItsCorners() {
        Drawing circle = draw(CircleTool.ID, at(4, 110), at(5, 110));
        DrawingShape.Ellipse round = (DrawingShape.Ellipse) shapes(circle).get(0);
        assertEquals(80, round.radiusX(), 1e-9);
        assertEquals(round.radiusX(), round.radiusY());
        assertTrue(hitTest.at(List.of(circle), null, projection, round.centerX(), round.centerY() - 80).isPresent());
        assertTrue(hitTest.at(List.of(circle), null, projection, round.centerX(), round.centerY()).isEmpty(), "inside is free");

        Drawing ellipse = draw(EllipseTool.ID, at(2, 120), at(6, 100));
        DrawingShape.Ellipse oval = (DrawingShape.Ellipse) shapes(ellipse).get(0);
        assertEquals(projection.xOfIndex(4), oval.centerX(), 1e-9);
        assertEquals(projection.y(110), oval.centerY(), 1e-9);
        assertEquals(160, oval.radiusX(), 1e-9);
        assertEquals(100, oval.radiusY(), 1e-9);
    }

    @Test void triangleIsAClosedFilledPolygonWithThreeHandles() {
        Drawing triangle = draw(TriangleTool.ID, at(1, 100), at(5, 120), at(8, 104));
        DrawingShape.Polyline shape = (DrawingShape.Polyline) shapes(triangle).get(0);
        assertTrue(shape.closed() && shape.filled());
        assertEquals(3, shape.points().size());
        Drawing moved = editing.moveHandle(triangle, 1, projection.xOfIndex(5), projection.y(125), projection);
        assertEquals(125, moved.anchor(1).price(), 1e-9);
        assertEquals(triangle.anchor(0), moved.anchor(0));
    }

    @Test void freehandHasEndHandlesAndBendsTowardsTheDraggedEnd() {
        Drawing curve = draw(FreehandTool.ID, at(1, 100), at(2, 104), at(3, 101), at(4, 106), at(5, 103));
        DrawingTool tool = tools.find(FreehandTool.ID).orElseThrow();
        assertEquals(0, tool.anchorCount(), "anchors are recorded while dragging");
        assertEquals(5, ((DrawingShape.Polyline) shapes(curve).get(0)).points().size());
        List<Point> handles = tool.handles(curve, projection);
        assertEquals(2, handles.size());

        Drawing bent = editing.moveHandle(curve, 1, handles.get(1).x(), handles.get(1).y() - 40, projection);
        assertEquals(curve.anchor(0), bent.anchor(0), "far end fixed");
        assertEquals(107, bent.anchor(4).price(), 1e-9, "dragged end follows fully");
        assertEquals(103, bent.anchor(2).price(), 1e-9, "middle follows half way");
    }

    @Test void freehandSimplificationKeepsTheShape() {
        List<ChartPoint> straight = new ArrayList<>();
        for (int i = 0; i <= 8; i++) straight.add(at(i, 100 + i));
        straight.add(at(9, 90));
        List<ChartPoint> simplified = FreehandTool.simplify(straight, projection, FreehandTool.SIMPLIFY_TOLERANCE);
        assertEquals(List.of(straight.get(0), straight.get(8), straight.get(9)), simplified);
        Drawing finished = tools.find(FreehandTool.ID).orElseThrow()
                .finish(Drawing.create(FreehandTool.ID, straight, DrawingStyle.DEFAULT), projection);
        assertEquals(simplified, finished.anchors(), "the stored curve is thinned out");
    }

    @Test void everyToolCanBeDrawnMovedDeletedAndRestored() {
        List<Drawing> drawings = List.of(
                draw(FibonacciRetracementTool.ID, at(1, 100), at(6, 120)),
                draw(FibonacciFanTool.ID, at(1, 100), at(5, 120)),
                draw(FibonacciArcTool.ID, at(1, 100), at(4, 116)),
                draw(FibonacciTimeZoneTool.ID, at(1, 110), at(2, 110)),
                draw(GannFanTool.ID, at(0, 100), at(2, 104)),
                draw(RegressionChannelTool.ID, at(0, 100), at(9, 116)),
                draw(TextTool.ID, at(3, 110)).withAttribute(TextTool.TEXT, "Hinweis"),
                draw(ArrowTool.ID, at(1, 100), at(5, 110)),
                draw(CircleTool.ID, at(4, 110), at(5, 110)),
                draw(EllipseTool.ID, at(2, 120), at(6, 100)),
                draw(TriangleTool.ID, at(1, 100), at(5, 120), at(8, 104)),
                draw(FreehandTool.ID, at(1, 100), at(2, 104), at(3, 101)));
        assertEquals(AdvancedDrawingTools.all().size(), drawings.size());
        for (Drawing drawing : drawings) {
            assertFalse(shapes(drawing).isEmpty(), drawing.tool());
            Drawing moved = editing.move(drawing, 0, -20, projection);
            for (int i = 0; i < drawing.anchors().size(); i++) {
                assertEquals(drawing.anchor(i).price() + 2, moved.anchor(i).price(), 1e-9, drawing.tool() + " moved up 2 points");
                assertEquals(drawing.anchor(i).time(), moved.anchor(i).time());
            }
        }
        InMemoryDrawingStore store = new InMemoryDrawingStore();
        DrawingScope scope = scope();
        store.save(scope, drawings);
        List<Drawing> restored = store.load(scope);
        assertEquals(drawings, restored);
        List<Drawing> remaining = new ArrayList<>(restored);
        remaining.remove(6);
        store.save(scope, remaining);
        assertEquals(11, store.load(scope).size());
        assertTrue(store.load(scope).stream().noneMatch(d -> d.tool().equals(TextTool.ID)));
    }

    private static DrawingScope scope() {
        return new DrawingScope("DE0007164600", "ETR");
    }
}
