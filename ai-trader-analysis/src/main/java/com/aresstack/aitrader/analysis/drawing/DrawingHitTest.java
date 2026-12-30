package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;

import java.util.List;
import java.util.Optional;

/** Finds the drawing or handle under a pixel; works on shapes, so every registered tool is covered. */
public final class DrawingHitTest {
    /** Pixel distance that still counts as a hit. */
    public static final double TOLERANCE = 5;

    /**
     * A hit on a drawing.
     *
     * @param drawing the drawing under the pixel
     * @param handle  index of the handle (anchor) under the pixel, or -1 for the drawing's body
     * @param edge    the edge of that anchor when it was hit there, which moves one way only; null for the anchor itself
     */
    public record Hit(Drawing drawing, int handle, DrawingTool.Edge edge) {
        public Hit(Drawing drawing, int handle) {
            this(drawing, handle, null);
        }

        public boolean onHandle() {
            return handle >= 0;
        }
    }

    private final DrawingTools tools;

    public DrawingHitTest(DrawingTools tools) {
        this.tools = tools;
    }

    /**
     * The topmost hit at a pixel. Handles of the selected drawing win over everything else,
     * then drawings are tested from the last drawn (topmost) to the first.
     */
    public Optional<Hit> at(List<Drawing> drawings, String selectedId, ChartProjection projection, double x, double y) {
        for (Drawing drawing : drawings) {
            if (!drawing.id().equals(selectedId)) continue;
            DrawingTool tool = tools.find(drawing.tool()).orElse(null);
            if (tool == null) continue;
            List<Point> handles = tool.handles(drawing, projection);
            for (int i = 0; i < handles.size(); i++) {
                Point handle = handles.get(i);
                if (Math.abs(handle.x() - x) <= TOLERANCE + 1 && Math.abs(handle.y() - y) <= TOLERANCE + 1) {
                    return Optional.of(new Hit(drawing, i));
                }
            }
        }
        for (int i = drawings.size() - 1; i >= 0; i--) {
            Drawing drawing = drawings.get(i);
            DrawingTool tool = tools.find(drawing.tool()).orElse(null);
            if (tool == null) continue;
            DrawingTool.Edge edge = tool.edge(drawing, x, y, projection);
            if (edge != null) return Optional.of(new Hit(drawing, edge.anchor(), edge));
            for (DrawingShape shape : tool.shapes(drawing, projection)) {
                if (hits(shape, x, y)) return Optional.of(new Hit(drawing, -1));
            }
        }
        return Optional.empty();
    }

    /** Whether a pixel lies on (or, for filled shapes, inside) a shape. */
    public static boolean hits(DrawingShape shape, double x, double y) {
        return switch (shape) {
            case DrawingShape.Line line -> LineGeometry.distance(x, y, line.x1(), line.y1(), line.x2(), line.y2()) <= TOLERANCE;
            case DrawingShape.Polyline polyline -> hitsPolyline(polyline, x, y);
            case DrawingShape.Rectangle rect -> hitsRectangle(rect, x, y);
            case DrawingShape.Ellipse ellipse -> hitsEllipse(ellipse, x, y);
            case DrawingShape.Area area -> area.points().size() > 2 && LineGeometry.inside(area.points(), x, y);
            case DrawingShape.Zone zone -> x >= zone.x() && x <= zone.x() + zone.width() && y >= zone.y() && y <= zone.y() + zone.height();
            case DrawingShape.Level level -> LineGeometry.distance(x, y, level.x1(), level.y(), level.x2(), level.y()) <= TOLERANCE;
            case DrawingShape.Text text -> x >= text.x() - 2 && x <= text.x() + 7 * text.text().length() + 2
                    && y >= text.y() - 13 && y <= text.y() + 3;
        };
    }

    private static boolean hitsPolyline(DrawingShape.Polyline polyline, double x, double y) {
        List<Point> points = polyline.points();
        if (points.size() == 1) return Math.hypot(points.get(0).x() - x, points.get(0).y() - y) <= TOLERANCE;
        for (int i = 1; i < points.size(); i++) {
            Point a = points.get(i - 1);
            Point b = points.get(i);
            if (LineGeometry.distance(x, y, a.x(), a.y(), b.x(), b.y()) <= TOLERANCE) return true;
        }
        if (polyline.closed() && points.size() > 2) {
            Point a = points.get(points.size() - 1);
            Point b = points.get(0);
            if (LineGeometry.distance(x, y, a.x(), a.y(), b.x(), b.y()) <= TOLERANCE) return true;
            return polyline.filled() && LineGeometry.inside(points, x, y);
        }
        return false;
    }

    private static boolean hitsRectangle(DrawingShape.Rectangle rect, double x, double y) {
        boolean near = x >= rect.x() - TOLERANCE && x <= rect.x() + rect.width() + TOLERANCE
                && y >= rect.y() - TOLERANCE && y <= rect.y() + rect.height() + TOLERANCE;
        if (!near) return false;
        if (rect.filled()) return true;
        return Math.abs(x - rect.x()) <= TOLERANCE || Math.abs(x - rect.x() - rect.width()) <= TOLERANCE
                || Math.abs(y - rect.y()) <= TOLERANCE || Math.abs(y - rect.y() - rect.height()) <= TOLERANCE;
    }

    private static boolean hitsEllipse(DrawingShape.Ellipse ellipse, double x, double y) {
        double rx = Math.max(1, ellipse.radiusX());
        double ry = Math.max(1, ellipse.radiusY());
        double dx = (x - ellipse.centerX()) / rx;
        double dy = (y - ellipse.centerY()) / ry;
        double distance = Math.sqrt(dx * dx + dy * dy);
        if (ellipse.filled() && distance <= 1) return true;
        return Math.abs(distance - 1) * Math.min(rx, ry) <= TOLERANCE;
    }
}
