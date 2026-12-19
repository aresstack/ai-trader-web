package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.analysis.drawing.DrawingShape.Line;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DrawingEditingTest {
    private final DrawingTools tools = DrawingTools.standard();
    private final DrawingEditing editing = new DrawingEditing(tools);
    private final List<Candle> candles = DrawingFixtures.fiveMinuteSessions();
    private final LinearChartProjection projection = DrawingFixtures.projection(candles, AggregationPeriod.FIVE_MINUTES);

    private Drawing channel() {
        // Base line from candle 2 at 100 to candle 10 at 110; parallel line 5 above.
        ChartPoint a = new ChartPoint(projection.time(2), 100);
        ChartPoint b = new ChartPoint(projection.time(10), 110);
        ChartPoint c = new ChartPoint(projection.time(6), 110);
        return Drawing.create(TrendChannelTool.ID, List.of(a, b, c), DrawingStyle.DEFAULT);
    }

    @Test void channelDrawsBaseParallelAndMiddleLine() {
        List<DrawingShape> shapes = tools.find(TrendChannelTool.ID).orElseThrow().shapes(channel(), projection);
        List<Line> lines = shapes.stream().filter(Line.class::isInstance).map(Line.class::cast).toList();
        assertEquals(3, lines.size());
        double pixelsPerPoint = 400.0 / 40;
        assertEquals(-5 * pixelsPerPoint, lines.get(1).y1() - lines.get(0).y1(), 1e-6, "parallel line 5 points above");
        assertTrue(lines.get(2).guide(), "middle line is a guide");
        assertTrue(shapes.get(0) instanceof DrawingShape.Area, "the inside is filled first");
    }

    @Test void channelWidthChangesThroughItsThirdHandle() {
        Drawing channel = channel();
        DrawingShape.Point handle = tools.find(TrendChannelTool.ID).orElseThrow().handles(channel, projection).get(2);
        Drawing wider = editing.moveHandle(channel, 2, handle.x(), handle.y() - 50, projection);
        assertEquals(TrendChannelTool.offset(channel, projection) - 50, TrendChannelTool.offset(wider, projection), 1e-6);
        assertEquals(channel.anchor(0), wider.anchor(0));
        assertEquals(channel.anchor(1), wider.anchor(1));
        Drawing narrow = editing.setChannelWidth(wider, -20, projection);
        assertEquals(-20, TrendChannelTool.offset(narrow, projection), 1e-6);
    }

    @Test void turningTheBaseLineKeepsTheChannelWidth() {
        Drawing channel = channel();
        double before = TrendChannelTool.offset(channel, projection);
        Drawing turned = editing.moveHandle(channel, 1, projection.xOfIndex(14), projection.y(120), projection);
        assertEquals(before, TrendChannelTool.offset(turned, projection), 1e-6);
        assertEquals(14, projection.index(turned.anchor(1).time()), 1e-6);
        assertEquals(120, turned.anchor(1).price(), 1e-6);
    }

    @Test void movingTheWholeChannelShiftsAllAnchorsInTimeAndPrice() {
        Drawing channel = channel();
        Drawing moved = editing.move(channel, 3 * (800.0 / candles.size()), -40, projection);
        for (int i = 0; i < 3; i++) {
            assertEquals(projection.index(channel.anchor(i).time()) + 3, projection.index(moved.anchor(i).time()), 1e-6);
            assertEquals(channel.anchor(i).price() + 4, moved.anchor(i).price(), 1e-6);
        }
        assertEquals(TrendChannelTool.offset(channel, projection), TrendChannelTool.offset(moved, projection), 1e-6);
        assertEquals(channel.id(), moved.id());
    }

    @Test void horizontalLineKeepsItsPriceUnderZoomAndIntervalChange() {
        Drawing line = Drawing.create(HorizontalLineTool.ID, List.of(new ChartPoint(projection.time(5), 104.25)), DrawingStyle.DEFAULT);
        DrawingTool tool = tools.find(HorizontalLineTool.ID).orElseThrow();
        LinearChartProjection zoomed = DrawingFixtures.projection(candles, AggregationPeriod.FIVE_MINUTES, 6, 80, 100, 110);
        List<Candle> daily = DrawingFixtures.dailyCandles();
        LinearChartProjection dailyChart = DrawingFixtures.projection(daily, AggregationPeriod.ONE_DAY);
        for (ChartProjection view : List.of(projection, zoomed, dailyChart)) {
            Line shape = (Line) tool.shapes(line, view).get(0);
            assertEquals(104.25, view.price(shape.y1()), 1e-9);
            assertEquals(view.left(), shape.x1());
            assertEquals(view.right(), shape.x2());
        }
    }

    @Test void trendLineEndpointsFollowTheirTimesAcrossIntervals() {
        ChartPoint start = new ChartPoint(DrawingFixtures.DAY_ONE.plusSeconds(900), 101);
        ChartPoint end = new ChartPoint(DrawingFixtures.DAY_TWO.plusSeconds(1800), 115);
        Drawing trend = Drawing.create(TrendLineTool.ID, List.of(start, end), DrawingStyle.DEFAULT);
        LinearChartProjection daily = DrawingFixtures.projection(DrawingFixtures.dailyCandles(), AggregationPeriod.ONE_DAY);
        Line line = (Line) tools.find(TrendLineTool.ID).orElseThrow().shapes(trend, daily).get(0);
        assertTrue(daily.indexOfX(line.x1()) >= 0 && daily.indexOfX(line.x1()) < 1, "start on day one");
        assertTrue(daily.indexOfX(line.x2()) >= 1 && daily.indexOfX(line.x2()) < 2, "end on day two");
        assertEquals(101, daily.price(line.y1()), 1e-9);
        assertEquals(115, daily.price(line.y2()), 1e-9);
    }

    @Test void extendedTrendLineReachesTheRightEdge() {
        Drawing trend = Drawing.create(TrendLineTool.ID, List.of(new ChartPoint(projection.time(2), 100),
                new ChartPoint(projection.time(4), 102)), DrawingStyle.DEFAULT).withAttribute("extend", "right");
        Line line = (Line) tools.find(TrendLineTool.ID).orElseThrow().shapes(trend, projection).get(0);
        assertEquals(800, line.x2(), 1e-9);
        double candlesToEdge = projection.indexOfX(800) - 2;
        assertEquals(100 + candlesToEdge, projection.price(line.y2()), 1e-6);
    }

    @Test void rectangleCoversItsPriceAndTimeRange() {
        Drawing box = Drawing.create(RectangleTool.ID, List.of(new ChartPoint(projection.time(8), 120),
                new ChartPoint(projection.time(3), 105)), DrawingStyle.DEFAULT);
        DrawingShape.Rectangle rect = (DrawingShape.Rectangle) tools.find(RectangleTool.ID).orElseThrow().shapes(box, projection).get(0);
        assertEquals(projection.xOfIndex(3), rect.x(), 1e-6);
        assertEquals(projection.y(120), rect.y(), 1e-6);
        assertEquals(projection.xOfIndex(8) - projection.xOfIndex(3), rect.width(), 1e-6);
    }

    @Test void styleAndAttributesAreValidated() {
        assertThrows(IllegalArgumentException.class, () -> new DrawingStyle("red", 1, LineDash.SOLID));
        assertEquals(8, new DrawingStyle("#ff0000", 30, LineDash.DOTTED).width());
        Drawing line = Drawing.create(TrendLineTool.ID, List.of(new ChartPoint(DrawingFixtures.DAY_ONE, 1),
                new ChartPoint(DrawingFixtures.DAY_TWO, 2)), DrawingStyle.DEFAULT);
        assertEquals("right", line.withAttribute("extend", "right").attribute("extend"));
        assertEquals("", line.withAttribute("extend", "right").withAttribute("extend", "").attribute("extend"));
    }
}
