package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.analysis.drawing.DrawingShape.Line;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;

/** Pixel geometry shared by the tools and the hit test. */
public final class LineGeometry {
    private LineGeometry() {
    }

    /**
     * The segment from {@code a} to {@code b}, extended to the plot's left and/or right edge.
     * Extension follows the direction from the earlier to the later point in time.
     */
    public static Line segment(Point a, Point b, String extend, ChartProjection projection, boolean guide) {
        Point start = a.x() <= b.x() ? a : b;
        Point end = start == a ? b : a;
        boolean right = "right".equals(extend) || "both".equals(extend);
        boolean left = "both".equals(extend);
        double dx = end.x() - start.x();
        if (dx == 0 || (!left && !right)) return new Line(a.x(), a.y(), b.x(), b.y(), guide);
        double slope = (end.y() - start.y()) / dx;
        double x1 = start.x();
        double y1 = start.y();
        double x2 = end.x();
        double y2 = end.y();
        if (right && projection.right() > x2) {
            y2 += slope * (projection.right() - x2);
            x2 = projection.right();
        }
        if (left && projection.left() < x1) {
            y1 -= slope * (x1 - projection.left());
            x1 = projection.left();
        }
        return new Line(x1, y1, x2, y2, guide);
    }

    /** Vertical pixel of the straight line through {@code a} and {@code b} at {@code x}. */
    public static double yAt(Point a, Point b, double x) {
        double dx = b.x() - a.x();
        if (dx == 0) return a.y();
        return a.y() + (b.y() - a.y()) * (x - a.x()) / dx;
    }

    /** Distance from a pixel to a segment. */
    public static double distance(double px, double py, double x1, double y1, double x2, double y2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double length = dx * dx + dy * dy;
        double t = length == 0 ? 0 : Math.max(0, Math.min(1, ((px - x1) * dx + (py - y1) * dy) / length));
        double nx = x1 + t * dx - px;
        double ny = y1 + t * dy - py;
        return Math.sqrt(nx * nx + ny * ny);
    }

    /** Even-odd test whether a pixel lies inside a polygon. */
    public static boolean inside(java.util.List<Point> polygon, double x, double y) {
        boolean inside = false;
        for (int i = 0, j = polygon.size() - 1; i < polygon.size(); j = i++) {
            Point a = polygon.get(i);
            Point b = polygon.get(j);
            if ((a.y() > y) != (b.y() > y) && x < (b.x() - a.x()) * (y - a.y()) / (b.y() - a.y()) + a.x()) inside = !inside;
        }
        return inside;
    }
}
