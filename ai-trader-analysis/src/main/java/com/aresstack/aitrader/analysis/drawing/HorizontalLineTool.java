package com.aresstack.aitrader.analysis.drawing;

import java.util.List;

/** Horizontal line at one price: support, resistance or a price mark. */
public final class HorizontalLineTool implements DrawingTool {
    public static final String ID = "horizontal-line";

    @Override public String id() { return ID; }

    @Override public String label() { return "Horizontale Linie (Unterstützung, Widerstand, Kursmarke)"; }

    @Override public String icon() { return "M3 12 H21 M6 8 H6.01 M18 16 H18.01"; }

    @Override public int anchorCount() { return 1; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        double y = projection.y(drawing.anchor(0));
        return List.of(new DrawingShape.Line(projection.left(), y, projection.right(), y),
                new DrawingShape.Text(projection.left() + 4, y - 4, projection.formatPrice(drawing.anchor(0).price())));
    }

    /** The handle stays visible on the line even when the anchor's time is out of view. */
    @Override public List<DrawingShape.Point> handles(Drawing drawing, ChartProjection projection) {
        double x = Math.max(projection.left() + 10, Math.min(projection.right() - 10, projection.x(drawing.anchor(0))));
        return List.of(new DrawingShape.Point(x, projection.y(drawing.anchor(0))));
    }
}
