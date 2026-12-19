package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;

import java.util.List;

/** Circle around the first anchor through the second; stays round on screen whatever the zoom. */
public final class CircleTool implements DrawingTool {
    public static final String ID = "circle";

    @Override public String id() { return ID; }

    @Override public String label() { return "Kreis"; }

    @Override public String group() { return AdvancedDrawingTools.SHAPES; }

    @Override public String icon() { return "M12 4 A8 8 0 1 0 12.01 4 M12 12 H12.01"; }

    @Override public int anchorCount() { return 2; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Point center = Pixels.anchor(drawing, 0, projection);
        Point rim = Pixels.anchor(drawing, 1, projection);
        double radius = Math.hypot(rim.x() - center.x(), rim.y() - center.y());
        return List.of(new DrawingShape.Ellipse(center.x(), center.y(), radius, radius, false));
    }
}
