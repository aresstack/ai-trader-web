package com.aresstack.aitrader.analysis.drawing;

import java.util.List;

/** Vertical line at one point in time. */
public final class VerticalLineTool implements DrawingTool {
    public static final String ID = "vertical-line";

    @Override public String id() { return ID; }

    @Override public String label() { return "Vertikale Linie (Zeitmarke)"; }

    @Override public String icon() { return "M12 3 V21 M8 6 H8.01 M16 18 H16.01"; }

    @Override public int anchorCount() { return 1; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        double x = projection.x(drawing.anchor(0));
        return List.of(new DrawingShape.Line(x, projection.top(), x, projection.bottom()));
    }

    /** The handle stays visible on the line even when the anchor's price is out of view. */
    @Override public List<DrawingShape.Point> handles(Drawing drawing, ChartProjection projection) {
        double y = Math.max(projection.top() + 10, Math.min(projection.bottom() - 10, projection.y(drawing.anchor(0))));
        return List.of(new DrawingShape.Point(projection.x(drawing.anchor(0)), y));
    }
}
