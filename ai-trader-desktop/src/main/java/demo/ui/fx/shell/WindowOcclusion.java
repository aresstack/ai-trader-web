package demo.ui.fx.shell;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Pure geometry behind the window states of the task bar: how much of a window is hidden by the
 * windows stacked above it. Several covering windows count once where they overlap each other,
 * so a window hidden by two half-covering neighbours is fully covered, not covered twice.
 */
public final class WindowOcclusion {
    /** Share of a window that has to be hidden before it counts as covered. */
    public static final double COVERED_THRESHOLD = 0.75;

    /** An axis-aligned rectangle in a common coordinate space. */
    public record Rect(double x, double y, double width, double height) {
        public double right() {
            return x + width;
        }

        public double bottom() {
            return y + height;
        }

        public double area() {
            return Math.max(0, width) * Math.max(0, height);
        }

        boolean contains(double px, double py) {
            return px >= x && px < right() && py >= y && py < bottom();
        }

        /** The part of this rectangle inside the other one; empty when they do not meet. */
        Rect clip(Rect other) {
            double left = Math.max(x, other.x), top = Math.max(y, other.y);
            double rightEdge = Math.min(right(), other.right()), bottomEdge = Math.min(bottom(), other.bottom());
            return new Rect(left, top, Math.max(0, rightEdge - left), Math.max(0, bottomEdge - top));
        }
    }

    private WindowOcclusion() {
    }

    /**
     * Fraction of {@code window} (0 to 1) hidden by the union of the rectangles {@code above} it.
     * An empty window counts as fully visible.
     */
    public static double coveredFraction(Rect window, List<Rect> above) {
        double area = window.area();
        if (area <= 0 || above.isEmpty()) return 0;
        List<Rect> parts = new ArrayList<>();
        TreeSet<Double> xs = new TreeSet<>(List.of(window.x, window.right()));
        TreeSet<Double> ys = new TreeSet<>(List.of(window.y, window.bottom()));
        for (Rect rect : above) {
            Rect part = rect.clip(window);
            if (part.area() <= 0) continue;
            parts.add(part);
            xs.add(part.x);
            xs.add(part.right());
            ys.add(part.y);
            ys.add(part.bottom());
        }
        if (parts.isEmpty()) return 0;
        // Coordinate compression: every cell of the grid is either fully covered or fully free.
        double covered = 0;
        Double[] columns = xs.toArray(Double[]::new);
        Double[] rows = ys.toArray(Double[]::new);
        for (int i = 0; i + 1 < columns.length; i++) {
            double cx = (columns[i] + columns[i + 1]) / 2, cw = columns[i + 1] - columns[i];
            for (int j = 0; j + 1 < rows.length; j++) {
                double cy = (rows[j] + rows[j + 1]) / 2, ch = rows[j + 1] - rows[j];
                for (Rect part : parts) {
                    if (part.contains(cx, cy)) {
                        covered += cw * ch;
                        break;
                    }
                }
            }
        }
        return Math.min(1, covered / area);
    }

    /** True when the window is hidden beyond the threshold by the rectangles above it. */
    public static boolean isCovered(Rect window, List<Rect> above) {
        return coveredFraction(window, above) >= COVERED_THRESHOLD;
    }
}
