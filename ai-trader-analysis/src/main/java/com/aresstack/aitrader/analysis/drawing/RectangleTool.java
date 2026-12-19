package com.aresstack.aitrader.analysis.drawing;

import java.util.List;

/** Rectangle marking a price and time range between two opposite corners. */
public final class RectangleTool implements DrawingTool {
    public static final String ID = "rectangle";

    @Override public String id() { return ID; }

    @Override public String label() { return "Rechteck (Kurs- und Zeitbereich)"; }

    @Override public String icon() { return "M4 6 H20 V18 H4 Z"; }

    @Override public int anchorCount() { return 2; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        double x1 = projection.x(drawing.anchor(0));
        double y1 = projection.y(drawing.anchor(0));
        double x2 = projection.x(drawing.anchor(1));
        double y2 = projection.y(drawing.anchor(1));
        return List.of(new DrawingShape.Rectangle(Math.min(x1, x2), Math.min(y1, y2), Math.abs(x2 - x1), Math.abs(y2 - y1), true));
    }
}
