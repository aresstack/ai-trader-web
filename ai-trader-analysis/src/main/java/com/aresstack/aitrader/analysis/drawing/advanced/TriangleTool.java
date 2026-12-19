package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;

import java.util.List;

/** Triangle through three freely chosen points, e.g. for triangle formations. */
public final class TriangleTool implements DrawingTool {
    public static final String ID = "triangle";

    @Override public String id() { return ID; }

    @Override public String label() { return "Dreieck"; }

    @Override public String group() { return AdvancedDrawingTools.SHAPES; }

    @Override public String icon() { return "M12 4 L21 20 H3 Z"; }

    @Override public int anchorCount() { return 3; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        return List.of(new DrawingShape.Polyline(handles(drawing, projection), true, true));
    }
}
