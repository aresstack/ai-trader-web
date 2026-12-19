package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DrawingHitTestTest {
    private final DrawingTools tools = DrawingTools.standard();
    private final DrawingHitTest hitTest = new DrawingHitTest(tools);
    private final List<Candle> candles = DrawingFixtures.fiveMinuteSessions();
    private final LinearChartProjection projection = DrawingFixtures.projection(candles, AggregationPeriod.FIVE_MINUTES);

    @Test void selectsTheLineUnderThePointer() {
        Drawing trend = Drawing.create(TrendLineTool.ID, List.of(new ChartPoint(projection.time(2), 100),
                new ChartPoint(projection.time(10), 110)), DrawingStyle.DEFAULT);
        Drawing level = Drawing.create(HorizontalLineTool.ID, List.of(new ChartPoint(projection.time(0), 125)), DrawingStyle.DEFAULT);
        List<Drawing> drawings = List.of(trend, level);
        double midX = (projection.xOfIndex(2) + projection.xOfIndex(10)) / 2;
        double midY = projection.y(105);
        assertEquals(trend, hitTest.at(drawings, null, projection, midX, midY + 3).orElseThrow().drawing());
        assertEquals(level, hitTest.at(drawings, null, projection, 700, projection.y(125) - 2).orElseThrow().drawing());
        assertTrue(hitTest.at(drawings, null, projection, midX, midY + 40).isEmpty());
    }

    @Test void handlesOnlyCountForTheSelectedDrawing() {
        Drawing trend = Drawing.create(TrendLineTool.ID, List.of(new ChartPoint(projection.time(2), 100),
                new ChartPoint(projection.time(10), 110)), DrawingStyle.DEFAULT);
        double x = projection.xOfIndex(10);
        double y = projection.y(110);
        assertEquals(-1, hitTest.at(List.of(trend), null, projection, x, y).orElseThrow().handle());
        assertEquals(1, hitTest.at(List.of(trend), trend.id(), projection, x, y).orElseThrow().handle());
    }

    @Test void topmostDrawingWins() {
        Drawing lower = Drawing.create(RectangleTool.ID, List.of(new ChartPoint(projection.time(1), 120),
                new ChartPoint(projection.time(20), 95)), DrawingStyle.DEFAULT);
        Drawing upper = Drawing.create(RectangleTool.ID, List.of(new ChartPoint(projection.time(5), 110),
                new ChartPoint(projection.time(8), 105)), DrawingStyle.DEFAULT);
        assertEquals(upper, hitTest.at(List.of(lower, upper), null, projection, projection.xOfIndex(6), projection.y(107))
                .orElseThrow().drawing());
    }

    @Test void channelIsHitInsideAndOnItsLines() {
        Drawing channel = Drawing.create(TrendChannelTool.ID, List.of(new ChartPoint(projection.time(2), 100),
                new ChartPoint(projection.time(10), 100), new ChartPoint(projection.time(6), 110)), DrawingStyle.DEFAULT);
        assertTrue(hitTest.at(List.of(channel), null, projection, projection.xOfIndex(6), projection.y(104)).isPresent());
        assertTrue(hitTest.at(List.of(channel), null, projection, projection.xOfIndex(6), projection.y(115)).isEmpty());
    }

    @Test void coversEveryShapeKind() {
        var p = List.of(new DrawingShape.Point(0, 0), new DrawingShape.Point(40, 0), new DrawingShape.Point(0, 40));
        assertTrue(DrawingHitTest.hits(new DrawingShape.Polyline(p, true, true), 10, 10));
        assertFalse(DrawingHitTest.hits(new DrawingShape.Polyline(p, false, false), 10, 10));
        assertTrue(DrawingHitTest.hits(new DrawingShape.Ellipse(50, 50, 20, 10, false), 70, 50));
        assertFalse(DrawingHitTest.hits(new DrawingShape.Ellipse(50, 50, 20, 10, false), 50, 50));
        assertTrue(DrawingHitTest.hits(new DrawingShape.Text(10, 20, "Hallo"), 15, 15));
        assertFalse(DrawingHitTest.hits(new DrawingShape.Rectangle(0, 0, 100, 100, false), 50, 50));
    }
}
