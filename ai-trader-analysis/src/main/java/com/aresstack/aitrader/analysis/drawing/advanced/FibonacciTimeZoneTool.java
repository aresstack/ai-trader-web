package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Line;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.analytics.FibonacciAnalysis;
import com.aresstack.aitrader.analysis.drawing.analytics.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * Fibonacci time zones: vertical lines after 1, 2, 3, 5, 8, 13 … units, the unit being the
 * distance between both anchors in candles. Counting in candles skips nights and weekends.
 */
public final class FibonacciTimeZoneTool implements DrawingTool {
    public static final String ID = "fibonacci-time-zones";

    @Override public String id() { return ID; }

    @Override public String label() { return "Fibonacci-Zeitzonen"; }

    @Override public String group() { return AdvancedDrawingTools.ANALYSIS; }

    @Override public String icon() { return "M3 4 V20 M5 4 V20 M8 4 V20 M12 4 V20 M18 4 V20"; }

    @Override public int anchorCount() { return 2; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Point a = Pixels.anchor(drawing, 0, projection);
        Point b = Pixels.anchor(drawing, 1, projection);
        List<DrawingShape> shapes = new ArrayList<>();
        shapes.add(new Line(a.x(), a.y(), b.x(), b.y(), true));
        for (Level zone : zones(drawing, projection)) {
            double x = projection.xOfIndex(zone.position());
            shapes.add(new Line(x, projection.top(), x, projection.bottom()));
            shapes.add(new DrawingShape.Text(x + Pixels.LABEL_GAP, projection.top() + 12, zone.ratio().label()));
        }
        return shapes;
    }

    /** Zones in candle index up to the plot edge in the direction of the second anchor. */
    public static List<Level> zones(Drawing drawing, ChartProjection projection) {
        double x0 = projection.index(drawing.anchor(0).time());
        double x1 = projection.index(drawing.anchor(1).time());
        double limit = projection.indexOfX(x1 >= x0 ? projection.right() : projection.left());
        return FibonacciAnalysis.timeZones(x0, x1, limit);
    }
}
