package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.analysis.drawing.DrawingShape.Line;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;

import java.util.List;

/**
 * Parallel trend channel: a base line through anchors 0 and 1 and a parallel line through anchor 2.
 *
 * <p>Anchor 2 sits on the parallel line above the middle of the base line, so its handle changes
 * the width; turning or stretching the base line keeps the width in pixels.
 */
public final class TrendChannelTool implements DrawingTool {
    public static final String ID = "trend-channel";

    @Override public String id() { return ID; }

    @Override public String label() { return "Trendkanal"; }

    @Override public String icon() { return "M3 15 L17 4 M7 20 L21 9 M5 17.5 L19 6.5"; }

    @Override public int anchorCount() { return 3; }

    @Override public boolean extendable() { return true; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Point a = pixel(drawing.anchor(0), projection);
        Point b = pixel(drawing.anchor(1), projection);
        double offset = offset(drawing, projection);
        Point a2 = new Point(a.x(), a.y() + offset);
        Point b2 = new Point(b.x(), b.y() + offset);
        Point am = new Point(a.x(), a.y() + offset / 2);
        Point bm = new Point(b.x(), b.y() + offset / 2);
        String extend = drawing.attribute("extend");
        Line base = LineGeometry.segment(a, b, extend, projection, false);
        Line parallel = LineGeometry.segment(a2, b2, extend, projection, false);
        Line middle = LineGeometry.segment(am, bm, extend, projection, true);
        DrawingShape.Area inside = new DrawingShape.Area(List.of(new Point(base.x1(), base.y1()), new Point(base.x2(), base.y2()),
                new Point(parallel.x2(), parallel.y2()), new Point(parallel.x1(), parallel.y1())));
        return List.of(inside, base, parallel, middle);
    }

    @Override public List<Point> handles(Drawing drawing, ChartProjection projection) {
        Point a = pixel(drawing.anchor(0), projection);
        Point b = pixel(drawing.anchor(1), projection);
        double offset = offset(drawing, projection);
        return List.of(a, b, new Point((a.x() + b.x()) / 2, (a.y() + b.y()) / 2 + offset));
    }

    @Override public Drawing moveAnchor(Drawing drawing, int anchor, double x, double y, ChartProjection projection) {
        Point a = pixel(drawing.anchor(0), projection);
        Point b = pixel(drawing.anchor(1), projection);
        double offset = anchor == 2 ? y - LineGeometry.yAt(a, b, x) : offset(drawing, projection);
        Drawing moved = anchor == 2 ? drawing : drawing.withAnchor(anchor, projection.point(x, y));
        return withOffset(moved, offset, projection);
    }

    /** The channel with its parallel line at a vertical pixel distance from the base line. */
    public static Drawing withOffset(Drawing drawing, double offset, ChartProjection projection) {
        Point a = pixel(drawing.anchor(0), projection);
        Point b = pixel(drawing.anchor(1), projection);
        double middle = (a.x() + b.x()) / 2;
        ChartPoint third = projection.point(middle, LineGeometry.yAt(a, b, middle) + offset);
        return drawing.anchors().size() > 2 ? drawing.withAnchor(2, third)
                : drawing.withAnchors(List.of(drawing.anchor(0), drawing.anchor(1), third));
    }

    /** Vertical pixel distance of the parallel line from the base line. */
    public static double offset(Drawing drawing, ChartProjection projection) {
        if (drawing.anchors().size() < 3) return 0;
        Point a = pixel(drawing.anchor(0), projection);
        Point b = pixel(drawing.anchor(1), projection);
        Point c = pixel(drawing.anchor(2), projection);
        return c.y() - LineGeometry.yAt(a, b, c.x());
    }

    private static Point pixel(ChartPoint point, ChartProjection projection) {
        return new Point(projection.x(point), projection.y(point));
    }
}
