package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Line;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.analytics.FibonacciAnalysis;
import com.aresstack.aitrader.analysis.drawing.analytics.Ray;

import java.util.ArrayList;
import java.util.List;

/** Fibonacci fan: rays from the swing's start through the Fibonacci divisions of its price span. */
public final class FibonacciFanTool implements DrawingTool {
    public static final String ID = "fibonacci-fan";

    @Override public String id() { return ID; }

    @Override public String label() { return "Fibonacci-Fächer"; }

    @Override public String group() { return AdvancedDrawingTools.ANALYSIS; }

    @Override public String icon() { return "M3 20 L21 4 M3 20 L21 9 M3 20 L21 14 M3 20 L21 18"; }

    @Override public int anchorCount() { return 2; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Point a = Pixels.anchor(drawing, 0, projection);
        Point b = Pixels.anchor(drawing, 1, projection);
        List<DrawingShape> shapes = new ArrayList<>();
        shapes.add(new Line(a.x(), a.y(), b.x(), b.y(), true));
        for (Ray ray : rays(drawing, projection)) {
            Line line = Pixels.ray(ray, projection);
            shapes.add(line);
            Pixels.captionAtEnd(line, ray.ratio().label(), projection).ifPresent(shapes::add);
        }
        return shapes;
    }

    /** The rays in candle index and price. */
    public static List<Ray> rays(Drawing drawing, ChartProjection projection) {
        return FibonacciAnalysis.fan(projection.index(drawing.anchor(0).time()), drawing.anchor(0).price(),
                projection.index(drawing.anchor(1).time()), drawing.anchor(1).price(), FibonacciAnalysis.FAN);
    }
}
