package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;

import java.util.List;

/** Ellipse inscribed in the rectangle spanned by two opposite corners, e.g. to mark a formation. */
public final class EllipseTool implements DrawingTool {
    public static final String ID = "ellipse";

    @Override public String id() { return ID; }

    @Override public String label() { return "Ellipse"; }

    @Override public String group() { return AdvancedDrawingTools.SHAPES; }

    @Override public String icon() { return "M2 12 A10 6 0 1 0 22 12 A10 6 0 1 0 2 12"; }

    @Override public int anchorCount() { return 2; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Point a = Pixels.anchor(drawing, 0, projection);
        Point b = Pixels.anchor(drawing, 1, projection);
        return List.of(new DrawingShape.Ellipse((a.x() + b.x()) / 2, (a.y() + b.y()) / 2,
                Math.abs(b.x() - a.x()) / 2, Math.abs(b.y() - a.y()) / 2, false));
    }
}
