package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;

import java.util.List;

/** Arrow from the first to the second anchor with a filled head of constant pixel size. */
public final class ArrowTool implements DrawingTool {
    public static final String ID = "arrow";
    static final double HEAD_LENGTH = 12;
    static final double HEAD_HALF_WIDTH = 5;

    @Override public String id() { return ID; }

    @Override public String label() { return "Pfeil"; }

    @Override public String group() { return AdvancedDrawingTools.SHAPES; }

    @Override public String icon() { return "M4 20 L20 4 M11 4 H20 V13"; }

    @Override public int anchorCount() { return 2; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Point a = Pixels.anchor(drawing, 0, projection);
        Point b = Pixels.anchor(drawing, 1, projection);
        double length = Math.hypot(b.x() - a.x(), b.y() - a.y());
        if (length < 1) return List.of(new DrawingShape.Line(a.x(), a.y(), b.x(), b.y()));
        double ux = (b.x() - a.x()) / length;
        double uy = (b.y() - a.y()) / length;
        double head = Math.min(HEAD_LENGTH, length);
        double bx = b.x() - ux * head;
        double by = b.y() - uy * head;
        double half = HEAD_HALF_WIDTH * head / HEAD_LENGTH;
        DrawingShape.Polyline tip = new DrawingShape.Polyline(List.of(b,
                new Point(bx - uy * half, by + ux * half), new Point(bx + uy * half, by - ux * half)), true, true);
        return List.of(new DrawingShape.Line(a.x(), a.y(), bx, by), tip);
    }
}
