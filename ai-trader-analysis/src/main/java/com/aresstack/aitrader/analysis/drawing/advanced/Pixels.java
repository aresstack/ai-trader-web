package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Line;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.analytics.Ray;

import java.util.ArrayList;
import java.util.List;

/** Pixel helpers shared by the advanced tools. */
final class Pixels {
    /** Space between a line and its caption. */
    static final double LABEL_GAP = 4;

    private Pixels() {
    }

    static Point of(ChartPoint point, ChartProjection projection) {
        return new Point(projection.x(point), projection.y(point));
    }

    static Point anchor(Drawing drawing, int index, ChartProjection projection) {
        return of(drawing.anchor(index), projection);
    }

    /** A fan ray from its origin to the plot edge it runs towards. */
    static Line ray(Ray ray, ChartProjection projection) {
        double edge = ray.direction() > 0 ? projection.right() : projection.left();
        double endIndex = projection.indexOfX(edge);
        double x1 = projection.xOfIndex(ray.originX());
        double y1 = projection.y(ray.originY());
        double x2 = projection.xOfIndex(endIndex);
        double y2 = projection.y(ray.priceAt(endIndex));
        if (ray.direction() > 0 ? x2 <= x1 : x2 >= x1) return new Line(x1, y1, x1, y1);
        // Stop where the ray leaves the plot at the top or bottom, so its caption stays next to it.
        double limit = y2 < projection.top() ? projection.top() : y2 > projection.bottom() ? projection.bottom() : y2;
        if (limit != y2 && y2 != y1 && (limit - y1) / (y2 - y1) > 0) {
            double t = (limit - y1) / (y2 - y1);
            x2 = x1 + (x2 - x1) * t;
            y2 = limit;
        }
        return new Line(x1, y1, x2, y2);
    }

    /**
     * Caption at the end of a ray, kept inside the plot; none when the ray ends outside the plot,
     * so an invisible fan leaves no labels behind that would catch clicks.
     */
    static java.util.Optional<DrawingShape.Text> captionAtEnd(Line line, String text, ChartProjection projection) {
        if (line.y2() < projection.top() - 0.5 || line.y2() > projection.bottom() + 0.5
                || line.x2() < projection.left() - 0.5 || line.x2() > projection.right() + 0.5) {
            return java.util.Optional.empty();
        }
        double width = 7 * text.length();
        double x = line.x2() >= line.x1() ? line.x2() - width - LABEL_GAP : line.x2() + LABEL_GAP;
        x = Math.max(projection.left() + 2, Math.min(projection.right() - width - 2, x));
        double y = Math.max(projection.top() + 12, Math.min(projection.bottom() - 2, line.y2() - LABEL_GAP));
        return java.util.Optional.of(new DrawingShape.Text(x, y, text));
    }

    /** Polyline approximation of an elliptic arc; angles in radians, 0 = right, counter-clockwise on screen. */
    static DrawingShape.Polyline arc(double cx, double cy, double rx, double ry, double from, double to, int segments) {
        List<Point> points = new ArrayList<>(segments + 1);
        for (int i = 0; i <= segments; i++) {
            double angle = from + (to - from) * i / segments;
            points.add(new Point(cx + rx * Math.cos(angle), cy - ry * Math.sin(angle)));
        }
        return new DrawingShape.Polyline(points, false, false);
    }
}
