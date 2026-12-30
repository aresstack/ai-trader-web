package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Marks of a fall in a chart: the fall itself as a shaded step from the price before it to the present one, the zone
 * for an entry, and the days of the reports by their numbers. The chart paints them like drawings, but they stay
 * where they are.
 */
final class FallTool implements DrawingTool {
    static final String ID = "pullback-mark";
    static final double DISC = 7.5;
    private static final double TEXT = 11, DIGIT = 5.6;

    /** What a mark looks like for the present view of the chart. */
    interface Mark {
        List<DrawingShape> shapes(ChartProjection place);
    }

    private final Map<String, Mark> marks = new HashMap<>();
    private boolean out;

    void clear() {
        marks.clear();
    }

    /**
     * The chart lets the user take hold of every drawing under the mouse. These marks cannot be moved, so while it looks
     * for one they are not there, and the mouse moves the chart as everywhere else.
     */
    void out(boolean ofReach) {
        out = ofReach;
    }

    void put(String id, Mark mark) {
        marks.put(id, mark);
    }

    /** From the price before the fall to the newest one, with how far it is. */
    static Mark fall(int from, int to, double before, double price, String text) {
        return place -> {
            double left = place.xOfIndex(from), right = Math.max(left + 4, place.xOfIndex(to)), top = place.y(before), bottom = place.y(price);
            if (right < place.left() || left > place.right()) return List.of();
            double start = Math.max(place.left(), left), end = Math.min(place.right(), right);
            List<DrawingShape> shapes = new ArrayList<>();
            shapes.add(new DrawingShape.Area(List.of(new DrawingShape.Point(start, top), new DrawingShape.Point(end, top), new DrawingShape.Point(end, bottom), new DrawingShape.Point(start, bottom))));
            shapes.add(new DrawingShape.Line(start, top, end, top, true));
            // How far it is stands above the step, inside the picture.
            double width = text.length() * DIGIT;
            double x = Math.max(place.left() + 4, Math.min(place.right() - width - 6, (start + end - width) / 2));
            shapes.add(new DrawingShape.Text(x, Math.max(place.top() + TEXT, top - 5), text));
            return shapes;
        };
    }

    /** A band of prices from a day to the right edge. */
    static Mark band(int from, double low, double high, String text) {
        return place -> {
            double left = Math.max(place.left(), place.xOfIndex(from)), top = place.y(high), bottom = place.y(low);
            if (left > place.right()) return List.of();
            double height = Math.max(2, bottom - top);
            List<DrawingShape> shapes = new ArrayList<>();
            shapes.add(new DrawingShape.Area(List.of(new DrawingShape.Point(left, top), new DrawingShape.Point(place.right(), top),
                    new DrawingShape.Point(place.right(), top + height), new DrawingShape.Point(left, top + height))));
            shapes.add(new DrawingShape.Line(left, top, place.right(), top, true));
            shapes.add(new DrawingShape.Line(left, top + height, place.right(), top + height, true));
            if (place.right() - left > text.length() * DIGIT + 8 && height >= TEXT) shapes.add(new DrawingShape.Text(left + 4, top + height / 2 + 4, text));
            return shapes;
        };
    }

    /**
     * The number of a report above the candle of its day.
     *
     * @param level how many others of the same day stand below it
     */
    static Mark number(int candle, double high, int level, String number) {
        return place -> {
            DrawingShape.Point at = place(candle, high, level, place);
            if (at.x() < place.left() - DISC || at.x() > place.right() + DISC) return List.of();
            return List.of(new DrawingShape.Ellipse(at.x(), at.y(), DISC, DISC, true), new DrawingShape.Text(at.x() - number.length() * 2.9, at.y() + 3.8, number));
        };
    }

    /** The middle of that number. */
    static DrawingShape.Point place(int candle, double high, int level, ChartProjection place) {
        double y = Math.max(place.top() + DISC + 1, place.y(high) - DISC - 6 - level * (2 * DISC + 2));
        return new DrawingShape.Point(place.xOfIndex(candle), y);
    }

    @Override public String id() {
        return ID;
    }

    @Override public String label() {
        return "Rücksetzer";
    }

    @Override public String icon() {
        return "M4 6 L12 6 L20 18";
    }

    @Override public int anchorCount() {
        return 1;
    }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Mark mark = out ? null : marks.get(drawing.id());
        return mark == null ? List.of() : mark.shapes(projection);
    }

    @Override public List<DrawingShape.Point> handles(Drawing drawing, ChartProjection projection) {
        return List.of();
    }

    @Override public Drawing moveAnchor(Drawing drawing, int anchor, double x, double y, ChartProjection projection) {
        return drawing;
    }
}
