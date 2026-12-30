package demo.ui.fx.trading;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingTool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The way of one purchase through the chart: a line from where it was bought to where it was sold,
 * with what came of it. It is painted by the chart like a drawing, but it stays where it happened:
 * pointing at it selects it, dragging does nothing.
 */
final class PurchaseTool implements DrawingTool {
    static final String ID = "strategy-purchase";
    /** Below this width on screen the result has no room. */
    private static final double ROOM_FOR_TEXT = 46;

    private record Way(ChartPoint bought, ChartPoint sold, String text) {
    }

    private final Map<String, Way> ways = new HashMap<>();

    void clear() {
        ways.clear();
    }

    void put(String id, ChartPoint bought, ChartPoint sold, String text) {
        ways.put(id, new Way(bought, sold, text));
    }

    @Override public String id() { return ID; }

    @Override public String label() { return "Kauf und Verkauf"; }

    @Override public String icon() { return "M4 18 L20 6"; }

    @Override public int anchorCount() { return 2; }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        Way way = ways.get(drawing.id());
        if (way == null) return List.of();
        double x1 = projection.x(way.bought), y1 = projection.y(way.bought), x2 = projection.x(way.sold), y2 = projection.y(way.sold);
        List<DrawingShape> shapes = new ArrayList<>();
        shapes.add(new DrawingShape.Line(x1, y1, x2, y2));
        shapes.add(new DrawingShape.Ellipse(x1, y1, 2.5, 2.5, true));
        shapes.add(new DrawingShape.Ellipse(x2, y2, 2.5, 2.5, true));
        if (x2 - x1 >= ROOM_FOR_TEXT) {
            boolean rising = y2 <= y1;
            double x = Math.max(projection.left() + 4, Math.min(projection.right() - ROOM_FOR_TEXT, x2 - ROOM_FOR_TEXT + 6));
            shapes.add(new DrawingShape.Text(x, rising ? Math.max(projection.top() + 12, y2 - 7) : Math.min(projection.bottom() - 4, y2 + 15), way.text));
        }
        return shapes;
    }

    @Override public List<DrawingShape.Point> handles(Drawing drawing, ChartProjection projection) {
        Way way = ways.get(drawing.id());
        if (way == null) return List.of();
        return List.of(new DrawingShape.Point(projection.x(way.bought), projection.y(way.bought)),
                new DrawingShape.Point(projection.x(way.sold), projection.y(way.sold)));
    }

    @Override public Drawing moveAnchor(Drawing drawing, int anchor, double x, double y, ChartProjection projection) {
        return drawing;
    }
}
