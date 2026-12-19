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
 * Fibonacci arcs: half circles around the swing's end whose radii are the Fibonacci ratios of the
 * swing's length on screen. The arcs open towards the swing's start, i.e. downwards after a rise.
 */
public final class FibonacciArcTool implements DrawingTool {
    public static final String ID = "fibonacci-arc";
    private static final int SEGMENTS = 48;

    @Override public String id() { return ID; }

    @Override public String label() { return "Fibonacci-Bögen"; }

    @Override public String group() { return AdvancedDrawingTools.ANALYSIS; }

    @Override public String icon() { return "M4 6 A8 8 0 0 0 20 6 M8 6 A4 4 0 0 0 16 6 M12 6 V20"; }

    @Override public int anchorCount() { return 2; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Point a = Pixels.anchor(drawing, 0, projection);
        Point b = Pixels.anchor(drawing, 1, projection);
        double distance = Math.hypot(b.x() - a.x(), b.y() - a.y());
        boolean downwards = a.y() >= b.y();
        double from = downwards ? Math.PI : 0;
        double to = downwards ? 2 * Math.PI : Math.PI;
        List<DrawingShape> shapes = new ArrayList<>();
        shapes.add(new Line(a.x(), a.y(), b.x(), b.y(), true));
        for (Level radius : FibonacciAnalysis.arcRadii(distance, FibonacciAnalysis.FAN)) {
            double r = radius.position();
            if (r < 1) continue;
            shapes.add(Pixels.arc(b.x(), b.y(), r, r, from, to, SEGMENTS));
            double labelY = downwards ? b.y() + r - Pixels.LABEL_GAP : b.y() - r - Pixels.LABEL_GAP;
            shapes.add(new DrawingShape.Text(b.x() + Pixels.LABEL_GAP, labelY, radius.ratio().label()));
        }
        return shapes;
    }
}
