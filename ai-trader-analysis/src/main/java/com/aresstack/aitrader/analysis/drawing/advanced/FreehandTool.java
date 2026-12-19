package com.aresstack.aitrader.analysis.drawing.advanced;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingShape.Point;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;
import com.aresstack.aitrader.analysis.drawing.LineGeometry;

import java.util.ArrayList;
import java.util.List;

/**
 * Freehand curve recorded while dragging. Only its two ends have handles; dragging an end bends
 * the curve towards it, the far end staying fixed.
 */
public final class FreehandTool implements DrawingTool {
    public static final String ID = "freehand";
    /** Pixel tolerance used by {@link #simplify}. */
    public static final double SIMPLIFY_TOLERANCE = 1.5;

    @Override public String id() { return ID; }

    @Override public String label() { return "Freihandkurve"; }

    @Override public String group() { return AdvancedDrawingTools.SHAPES; }

    @Override public String icon() { return "M3 17 C6 8 9 8 11 13 S16 19 21 6"; }

    @Override public int anchorCount() { return 0; }

    /** Thins out the points recorded while dragging before the curve is stored. */
    @Override public Drawing finish(Drawing drawing, ChartProjection projection) {
        return drawing.withAnchors(simplify(drawing.anchors(), projection, SIMPLIFY_TOLERANCE));
    }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        return List.of(new DrawingShape.Polyline(points(drawing, projection), false, false));
    }

    @Override public List<Point> handles(Drawing drawing, ChartProjection projection) {
        List<Point> points = points(drawing, projection);
        return points.size() == 1 ? points : List.of(points.get(0), points.get(points.size() - 1));
    }

    @Override public Drawing moveAnchor(Drawing drawing, int handle, double x, double y, ChartProjection projection) {
        List<Point> points = points(drawing, projection);
        int n = points.size();
        if (n == 1) return drawing.withAnchor(0, projection.point(x, y));
        Point grabbed = handle == 0 ? points.get(0) : points.get(n - 1);
        double dx = x - grabbed.x();
        double dy = y - grabbed.y();
        List<ChartPoint> moved = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double weight = handle == 0 ? 1 - i / (double) (n - 1) : i / (double) (n - 1);
            Point p = points.get(i);
            moved.add(projection.point(p.x() + dx * weight, p.y() + dy * weight));
        }
        return drawing.withAnchors(moved);
    }

    /**
     * Thin out the points recorded while dragging (Ramer–Douglas–Peucker in pixels), so a curve
     * keeps its shape with far fewer stored anchors.
     */
    public static List<ChartPoint> simplify(List<ChartPoint> anchors, ChartProjection projection, double tolerance) {
        if (anchors.size() < 3) return List.copyOf(anchors);
        List<Point> pixels = anchors.stream().map(anchor -> Pixels.of(anchor, projection)).toList();
        boolean[] keep = new boolean[anchors.size()];
        keep[0] = true;
        keep[anchors.size() - 1] = true;
        mark(pixels, 0, anchors.size() - 1, tolerance, keep);
        List<ChartPoint> result = new ArrayList<>();
        for (int i = 0; i < anchors.size(); i++) if (keep[i]) result.add(anchors.get(i));
        return List.copyOf(result);
    }

    private static void mark(List<Point> points, int first, int last, double tolerance, boolean[] keep) {
        if (last - first < 2) return;
        Point a = points.get(first);
        Point b = points.get(last);
        double farthest = -1;
        int index = -1;
        for (int i = first + 1; i < last; i++) {
            Point p = points.get(i);
            double distance = LineGeometry.distance(p.x(), p.y(), a.x(), a.y(), b.x(), b.y());
            if (distance > farthest) {
                farthest = distance;
                index = i;
            }
        }
        if (farthest <= tolerance) return;
        keep[index] = true;
        mark(points, first, index, tolerance, keep);
        mark(points, index, last, tolerance, keep);
    }

    private static List<Point> points(Drawing drawing, ChartProjection projection) {
        return drawing.anchors().stream().map(anchor -> Pixels.of(anchor, projection)).toList();
    }
}
