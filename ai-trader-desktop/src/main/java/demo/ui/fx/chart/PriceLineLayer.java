package demo.ui.fx.chart;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.PriceLines.Kind;
import com.aresstack.aitrader.application.chart.PriceLines.Line;
import com.aresstack.aitrader.application.chart.PriceLines.Shown;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Horizontal price lines other parts of the program show in the chart: an alarm, an order, entry, stop
 * and target of a plan, the barrier of a knock-out ({@link PriceLines}). A thin line with a small tag at
 * its right end and the price on the axis; where another price already stands there, the tag says it. Tags at
 * the same height stand beside each other as far as the middle of the picture, for the prices are what the user
 * looks at; a line that finds no room there shows its tag under the mouse. Of the lines outside the visible
 * prices the nearest leaves its tag at the edge it lies behind; the others are counted beside it, and the mouse
 * on that number lists all.
 *
 * <p>A line its owner lets move is taken with the mouse, at the line or at its tag. Meanwhile it is drawn
 * on the layer that follows the mouse, so the picture below stands still. The new price counts once the line
 * is let go; Escape puts it back.
 */
final class PriceLineLayer {
    private static final Font TAG = Font.font("System", 10);
    private static final double TAG_HEIGHT = 15;
    /** How near the mouse has to be to a line, in pixels. */
    private static final double GRAB = 4;
    private static final double GAP = 3;

    /** A line and the price the user has brought it to. */
    record Moved(Shown shown, BigDecimal price) {
    }

    /**
     * A line as the last pass drew it.
     *
     * @param text what its tag says
     * @param tag  left, top, right, bottom, or null where there was no room for it
     */
    private record Placed(Shown shown, String text, double y, double[] tag, boolean outside) {
        private boolean tagged(double x, double y) {
            return tag != null && inside(tag, x, y);
        }
    }

    /** Several lines behind one edge of the picture: the box that counts them, and the list under the mouse. */
    private record Edge(boolean top, double[] count, double[] list, List<Placed> rows) {
        private boolean holds(double x, double y) {
            return inside(count, x, y) || inside(list, x, y);
        }
    }

    private List<Shown> lines = List.of();
    private final List<Placed> placed = new ArrayList<>();
    private final List<Edge> edges = new ArrayList<>();
    /** Where the last pass wrote prices of lines on the axis: left, top, right, bottom. */
    private final List<double[]> prices = new ArrayList<>();
    /** The edge whose lines are listed right now, as long as the mouse stays on the list. */
    private Edge open;
    private Shown pointed;
    private Shown dragged;
    private BigDecimal draggedTo;
    /** Distance of the mouse from the line when it was taken, so the line does not jump. */
    private double grip;

    /** Returns whether anything changed. */
    boolean setLines(List<Shown> values) {
        List<Shown> next = values == null ? List.of() : List.copyOf(values);
        if (next.equals(lines)) return false;
        lines = next;
        if (dragged != null && next.stream().noneMatch(shown -> same(shown, dragged))) dragged = null;
        leave();
        return true;
    }

    List<Shown> lines() {
        return lines;
    }

    private static boolean same(Shown one, Shown other) {
        return one.source() == other.source() && one.line().id().equals(other.line().id());
    }

    // ── Painting ───────────────────────────────────────────────

    /**
     * Draws all lines but the one the mouse holds.
     *
     * @param taken boxes other tags at the right edge already fill: left, top, right, bottom
     * @param axis  heights on the price axis that already carry a label
     */
    void draw(GraphicsContext graphics, ChartPlot plot, List<double[]> taken, List<Double> axis) {
        placed.clear();
        edges.clear();
        prices.clear();
        if (lines.isEmpty() || plot.priceBottom() - plot.top() < 3 * TAG_HEIGHT) return;
        List<Shown> shown = lines.stream().filter(line -> dragged == null || !same(line, dragged))
                .sorted(Comparator.comparing((Shown line) -> line.line().price()).reversed()).toList();
        List<double[]> boxes = new ArrayList<>(taken);
        List<Shown> above = new ArrayList<>();
        List<Shown> below = new ArrayList<>();
        for (Shown line : shown) {
            double y = plot.y(line.line().price().doubleValue());
            if (y < plot.top()) above.add(line);
            else if (y > plot.priceBottom()) below.add(line);
            else {
                boolean free = axis.stream().noneMatch(other -> Math.abs(other - y) < TAG_HEIGHT);
                if (free) {
                    axisLabel(graphics, plot, line.line().price(), y, colour(line.line().kind(), plot.dark()));
                    axis.add(y);
                    prices.add(axisPlace(plot, y));
                }
                String text = fitting(line.line(), free ? text(line.line()) : pricedText(line.line(), plot), plot);
                placed.add(new Placed(line, text, y, place(boxes, plot, y, tagWidth(line.line(), text)), false));
            }
        }
        // First every line, then every tag: no line runs through the text of another one.
        for (Placed line : placed) stroke(graphics, plot, line.shown().line(), line.y(), 0.75, 1);
        for (Placed line : placed) if (line.tag() != null) tag(graphics, plot, line.shown().line(), line.text(), line.tag(), false, 1);
        if (!above.isEmpty()) edge(graphics, plot, above, true, boxes);
        if (!below.isEmpty()) edge(graphics, plot, below, false, boxes);
        // A list under the mouse goes along when the prices move below it.
        if (open != null) {
            boolean top = open.top();
            open = edges.stream().filter(edge -> edge.top() == top).findFirst().orElse(null);
        }
        graphics.setFont(CandleChart.LABEL);
    }

    /** What follows the mouse: the line it holds, or the one it points at in full strength. */
    void drawHover(GraphicsContext graphics, ChartPlot plot) {
        if (dragged != null) {
            Line line = new Line(dragged.line().id(), dragged.line().kind(), draggedTo, movedLabel(dragged.line(), draggedTo, plot), true);
            double y = plot.y(draggedTo.doubleValue());
            stroke(graphics, plot, line, y, 1, 1.5);
            tag(graphics, plot, line, text(line), place(new ArrayList<>(), plot, y, tagWidth(line, text(line))), true, 1);
            axisLabel(graphics, plot, draggedTo, y, colour(line.kind(), plot.dark()));
        } else if (open != null) {
            list(graphics, plot, open);
        } else if (pointed != null) {
            for (Placed line : placed) {
                if (!same(line.shown(), pointed)) continue;
                if (!line.outside()) stroke(graphics, plot, pointed.line(), line.y(), 1, 1.5);
                double[] box = line.tag() != null ? line.tag() : place(new ArrayList<>(), plot, line.y(), tagWidth(pointed.line(), line.text()));
                tag(graphics, plot, pointed.line(), line.text(), box, true, 1);
            }
        }
        graphics.setFont(CandleChart.LABEL);
    }

    /** The line nearest to an edge with its tag there, and beside it how many more lie behind it. */
    private void edge(GraphicsContext graphics, ChartPlot plot, List<Shown> lines, boolean top, List<double[]> boxes) {
        double y = top ? plot.top() + TAG_HEIGHT / 2 + 1 : plot.priceBottom() - TAG_HEIGHT / 2 - 1;
        Shown nearest = top ? lines.getLast() : lines.getFirst();
        double counted = lines.size() > 1 ? countWidth(lines.size() - 1) + GAP : 0;
        String text = fitting(nearest.line(), pricedText(nearest.line(), plot), room(plot) - counted);
        double[] box = place(boxes, plot, y, tagWidth(nearest.line(), text));
        if (box != null) {
            placed.add(new Placed(nearest, text, y, box, true));
            tag(graphics, plot, nearest.line(), text, box, false, 1);
        }
        int hidden = lines.size() - (box == null ? 0 : 1);
        if (hidden == 0) return;
        // The number is small, and without it nobody would find the lines behind the edge.
        double[] count = place(boxes, plot, y, countWidth(hidden), plot.left());
        if (count == null) return;
        String more = "+" + hidden;
        tag(graphics, plot, new Line("", Kind.IDEA, nearest.line().price(), more, false), more, count, false, 1);
        edges.add(listed(plot, lines, top, count));
    }

    private static double countWidth(int lines) {
        return width("+" + lines) + 10;
    }

    /** Where the list of an edge lies: all its lines by price, the nearest at the edge, over the row of the tags. */
    private static Edge listed(ChartPlot plot, List<Shown> lines, boolean top, double[] count) {
        double row = TAG_HEIGHT + 2;
        int room = Math.max(1, (int) ((plot.priceBottom() - plot.top() - 8) / row));
        // The far ones are left out where the picture is too low for all.
        List<Shown> shown = lines.size() <= room ? lines : top ? lines.subList(lines.size() - room, lines.size()) : lines.subList(0, room);
        List<String> texts = shown.stream().map(line -> fitting(line.line(), pricedText(line.line(), plot), plot)).toList();
        double widest = 0;
        for (int i = 0; i < shown.size(); i++) widest = Math.max(widest, tagWidth(shown.get(i).line(), texts.get(i)));
        double right = plot.right() - 1;
        double left = Math.min(count[0] - 2, right - widest - 6);
        double height = shown.size() * row + 4;
        double from = top ? plot.top() : plot.priceBottom() - height;
        List<Placed> rows = new ArrayList<>();
        for (int i = 0; i < shown.size(); i++) {
            double y = from + 3 + i * row;
            double width = tagWidth(shown.get(i).line(), texts.get(i));
            rows.add(new Placed(shown.get(i), texts.get(i), y + TAG_HEIGHT / 2, new double[] {right - 3 - width, y, right - 3, y + TAG_HEIGHT}, true));
        }
        return new Edge(top, count, new double[] {left, from, right, from + height}, rows);
    }

    private void list(GraphicsContext graphics, ChartPlot plot, Edge edge) {
        double[] box = edge.list();
        graphics.setFill(plot.colours().background());
        graphics.fillRoundRect(box[0], box[1], box[2] - box[0], box[3] - box[1], 6, 6);
        graphics.setStroke(colour(Kind.IDEA, plot.dark()));
        graphics.setLineWidth(1);
        graphics.strokeRoundRect(box[0] + 0.5, box[1] + 0.5, box[2] - box[0] - 1, box[3] - box[1] - 1, 6, 6);
        for (Placed row : edge.rows()) tag(graphics, plot, row.shown().line(), row.text(), row.tag(), pointed != null && same(row.shown(), pointed), 1);
    }

    /** The first free place for a tag at this height: at the right edge, whatever its width, or else beside others as far as the middle; null without one. */
    private static double[] place(List<double[]> boxes, ChartPlot plot, double y, double width) {
        return place(boxes, plot, y, width, (plot.left() + plot.right()) / 2);
    }

    /** @param least how far to the left a tag may give way to others */
    private static double[] place(List<double[]> boxes, ChartPlot plot, double y, double width, double least) {
        double top = Math.max(plot.top(), Math.min(plot.priceBottom() - TAG_HEIGHT, y - TAG_HEIGHT / 2));
        double right = plot.right() - GAP;
        boolean moved = true;
        while (moved) {
            moved = false;
            for (double[] box : boxes) {
                boolean beside = box[3] <= top || box[1] >= top + TAG_HEIGHT || box[2] <= right - width || box[0] >= right;
                if (beside) continue;
                right = box[0] - GAP;
                moved = true;
            }
            if (moved && right - width < least) return null;
        }
        if (right - width < plot.left()) return null;
        double[] tag = {right - width, top, right, top + TAG_HEIGHT};
        boxes.add(tag);
        return tag;
    }

    private static boolean inside(double[] box, double x, double y) {
        return x >= box[0] && x <= box[2] && y >= box[1] && y <= box[3];
    }

    private static void stroke(GraphicsContext graphics, ChartPlot plot, Line line, double y, double opacity, double width) {
        graphics.setStroke(colour(line.kind(), plot.dark()).deriveColor(0, 1, 1, opacity));
        graphics.setLineWidth(width);
        graphics.setLineDashes(switch (line.kind()) {
            case ENTRY, KNOCK_OUT -> null;
            case STRIKE -> new double[] {10, 4};
            case BREAK_EVEN -> new double[] {10, 3, 2, 3};
            case ALARM -> new double[] {2, 4};
            case STOP -> new double[] {3, 3};
            case ORDER, TARGET -> new double[] {7, 4};
            case IDEA -> new double[] {1, 4};
        });
        graphics.strokeLine(plot.left(), ChartPlot.snap(y), plot.right(), ChartPlot.snap(y));
        graphics.setLineDashes((double[]) null);
        graphics.setLineWidth(1);
    }

    private static void tag(GraphicsContext graphics, ChartPlot plot, Line line, String text, double[] box, boolean filled, double opacity) {
        Color colour = colour(line.kind(), plot.dark()).deriveColor(0, 1, 1, opacity);
        graphics.setFill(filled ? colour : plot.colours().background());
        graphics.fillRoundRect(box[0], box[1], box[2] - box[0], TAG_HEIGHT, 5, 5);
        graphics.setStroke(colour);
        graphics.setLineWidth(1);
        graphics.strokeRoundRect(box[0] + 0.5, box[1] + 0.5, box[2] - box[0] - 1, TAG_HEIGHT - 1, 5, 5);
        Color ink = filled ? Color.WHITE : colour;
        double x = box[0] + 5;
        if (line.kind() == Kind.ALARM) {
            bell(graphics, x - 1, box[1] + 2, ink);
            x += 12;
        }
        graphics.setFill(ink);
        graphics.setFont(TAG);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.fillText(text, x, box[1] + TAG_HEIGHT / 2);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    private static void bell(GraphicsContext graphics, double x, double y, Color colour) {
        graphics.save();
        graphics.translate(x, y);
        graphics.scale(0.46, 0.46);
        graphics.setStroke(colour);
        graphics.setLineWidth(2.2);
        graphics.beginPath();
        graphics.appendSVGPath(Icons.BELL);
        graphics.stroke();
        graphics.restore();
    }

    private static void axisLabel(GraphicsContext graphics, ChartPlot plot, BigDecimal price, double y, Color colour) {
        graphics.setFill(colour);
        graphics.fillRect(plot.right() + 1, y - 8, CandleChart.RIGHT - 2, 16);
        graphics.setFill(Color.WHITE);
        graphics.setFont(CandleChart.LABEL);
        graphics.setTextBaseline(VPos.CENTER);
        graphics.fillText(format(price, plot), plot.right() + 7, y);
        graphics.setTextBaseline(VPos.BASELINE);
    }

    /** Red and green belong to price moves; these colours keep apart from both on the light and the dark chart. */
    static Color colour(Kind kind, boolean dark) {
        return Color.web(switch (kind) {
            case ALARM -> dark ? "#d9a441" : "#a86f14";
            case ORDER -> dark ? "#6fa8dc" : "#2f6ea8";
            case ENTRY -> dark ? "#a7b4c4" : "#56657a";
            case STOP -> dark ? "#d98a5b" : "#b3591f";
            case TARGET -> dark ? "#5fb3c9" : "#1f7f99";
            case KNOCK_OUT -> dark ? "#b48ae0" : "#7d4bb5";
            case STRIKE -> dark ? "#9d93c4" : "#675c94";
            case BREAK_EVEN -> dark ? "#c79bc4" : "#8b5488";
            case IDEA -> dark ? "#9aa3ae" : "#7b8591";
        });
    }

    static String name(Kind kind) {
        return switch (kind) {
            case ALARM -> "Alarm";
            case ORDER -> "Order";
            case ENTRY -> "Einstieg";
            case STOP -> "Stopp";
            case TARGET -> "Ziel";
            case KNOCK_OUT -> "Knock-out";
            case STRIKE -> "Basispreis";
            case BREAK_EVEN -> "Gewinnschwelle";
            case IDEA -> "Idee";
        };
    }

    private static String text(Line line) {
        return line.label().isBlank() ? name(line.kind()) : line.label();
    }

    /** Without its place on the axis a line has to say its price itself, apart from a date or a price of something else in its label. */
    private static String pricedText(Line line, ChartPlot plot) {
        String price = format(line.price(), plot);
        String text = text(line);
        if (text.contains(price) || text.contains(plain(line.price()))) return text;
        // "DEMO01: Knock-out": the number in front only names the product.
        boolean number = text.substring(text.indexOf(": ") + 1).chars().anyMatch(Character::isDigit);
        return text + (number ? " · " : " ") + price;
    }

    /** A label that names its price, e.g. "Alarm unter 200,00", names the new one while the line moves. */
    private static String movedLabel(Line line, BigDecimal price, ChartPlot plot) {
        String text = text(line);
        String to = format(price, plot);
        for (String old : List.of(format(line.price(), plot), plain(line.price()))) {
            if (!old.isEmpty() && text.contains(old)) return text.replace(old, to);
        }
        return text;
    }

    private static String format(BigDecimal price, ChartPlot plot) {
        return AxisTicks.priceFormat(decimals(price, plot)).format(price);
    }

    private static String plain(BigDecimal price) {
        return price.toPlainString().replace('.', ',');
    }

    private static int decimals(BigDecimal price, ChartPlot plot) {
        return Math.max(plot.format().getMaximumFractionDigits(), Math.max(2, Math.min(4, price.stripTrailingZeros().scale())));
    }

    private static double room(ChartPlot plot) {
        return plot.right() - plot.left();
    }

    private static String fitting(Line line, String text, ChartPlot plot) {
        return fitting(line, text, room(plot));
    }

    /** A text wider than a narrow chart ends in dots. */
    private static String fitting(Line line, String text, double room) {
        double most = room - 2 * GAP;
        if (tagWidth(line, text) <= most) return text;
        int length = text.length();
        while (length > 1 && tagWidth(line, text.substring(0, length).strip() + "…") > most) length--;
        return text.substring(0, length).strip() + "…";
    }

    private static double tagWidth(Line line, String text) {
        return width(text) + 10 + (line.kind() == Kind.ALARM ? 12 : 0);
    }

    private static double width(String text) {
        Text measure = new Text(text);
        measure.setFont(TAG);
        return measure.getLayoutBounds().getWidth();
    }

    // ── Mouse ──────────────────────────────────────────────────

    /** The line under the mouse: its tag first, then the nearest line. */
    Optional<Shown> at(double x, double y) {
        return placeAt(x, y).map(Placed::shown);
    }

    private Optional<Placed> placeAt(double x, double y) {
        // The open list covers what lies below it.
        if (open != null) return open.rows().stream().filter(row -> row.tagged(x, y)).findFirst();
        Placed nearest = null;
        for (Placed line : placed) {
            if (line.tagged(x, y)) return Optional.of(line);
            if (line.outside() || Math.abs(line.y() - y) > GRAB) continue;
            if (nearest == null || Math.abs(line.y() - y) < Math.abs(nearest.y() - y)) nearest = line;
        }
        return Optional.ofNullable(nearest);
    }

    /** The mouse moved without a button; returns whether it can take a line here. */
    boolean hover(double x, double y) {
        if (open != null && !open.holds(x, y)) open = null;
        if (open == null) open = edges.stream().filter(edge -> inside(edge.count(), x, y)).findFirst().orElse(null);
        pointed = at(x, y).orElse(null);
        return pointed != null && pointed.line().movable();
    }

    void leave() {
        pointed = null;
        open = null;
    }

    /** Whether the lines behind an edge are listed right now. */
    boolean listing() {
        return open != null;
    }

    /** Takes a movable line under the mouse. */
    boolean press(double x, double y) {
        Placed place = placeAt(x, y).filter(line -> line.shown().line().movable()).orElse(null);
        if (place == null) return false;
        dragged = place.shown();
        draggedTo = dragged.line().price();
        grip = y - place.y();
        leave();
        return true;
    }

    void drag(double y, ChartPlot plot) {
        if (dragged == null) return;
        double line = Math.max(plot.top(), Math.min(plot.priceBottom(), y - grip));
        draggedTo = round(plot.price(line), plot);
    }

    boolean dragging() {
        return dragged != null;
    }

    /** The line the mouse holds and the price it stands at right now; empty while it holds none. */
    Optional<Moved> held() {
        return dragged == null ? Optional.empty() : Optional.of(new Moved(dragged, draggedTo));
    }

    /** Lets the line go; empty when it stands where it was. */
    Optional<Moved> release() {
        if (dragged == null) return Optional.empty();
        Shown shown = dragged;
        BigDecimal to = draggedTo;
        dragged = null;
        if (to.compareTo(shown.line().price()) == 0) return Optional.empty();
        // Stands at its new place until its owner answers with the lines as they are now.
        lines = lines.stream().map(line -> line == shown
                ? new Shown(line.source(), new Line(line.line().id(), line.line().kind(), to, line.line().label(), true)) : line).toList();
        return Optional.of(new Moved(shown, to));
    }

    boolean cancel() {
        boolean held = dragged != null;
        dragged = null;
        return held;
    }

    /** A round price near the mouse: whole steps of 1, 2 or 5, as fine as the picture tells apart. */
    static BigDecimal round(double price, ChartPlot plot) {
        return com.aresstack.aitrader.analysis.drawing.PriceSteps.round(price,
                (plot.maximum() - plot.minimum()) / Math.max(1, plot.priceBottom() - plot.top()), plot.format().getMaximumFractionDigits());
    }

    /**
     * Names a price of something that is drawn with a tag in its middle, and the price itself on the axis.
     *
     * @return where both stand: left, top, right, bottom; empty when the price is not in the picture
     */
    static List<double[]> name(GraphicsContext graphics, ChartPlot plot, Kind kind, String text, double price, double middle) {
        double y = plot.y(price);
        if (y < plot.top() || y > plot.priceBottom()) return List.of();
        BigDecimal exact = BigDecimal.valueOf(price).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        Line line = new Line("", kind, exact, text, false);
        double width = tagWidth(line, text), left = Math.max(plot.left(), Math.min(plot.right() - width, middle - width / 2));
        double top = Math.max(plot.top(), Math.min(plot.priceBottom() - TAG_HEIGHT, y - TAG_HEIGHT / 2));
        double[] tag = {left, top, left + width, top + TAG_HEIGHT};
        tag(graphics, plot, line, text, tag, false, 1);
        axisLabel(graphics, plot, exact, y, colour(kind, plot.dark()));
        graphics.setFont(CandleChart.LABEL);
        return List.of(tag, axisPlace(plot, y));
    }

    private static double[] axisPlace(ChartPlot plot, double y) {
        return new double[] {plot.right() + 1, y - 8, plot.right() + CandleChart.RIGHT - 1, y + 8};
    }

    /** The tag of a line in the picture or in the open list, null when it has none; for tests and for pointing at it. */
    double[] tagOf(String id) {
        List<Placed> all = new ArrayList<>(open == null ? List.of() : open.rows());
        all.addAll(placed);
        return all.stream().filter(line -> line.tag() != null && line.shown().line().id().equals(id)).map(Placed::tag).findFirst().orElse(null);
    }

    /** Every tag the picture shows right now, those of an open list and the prices on the axis included: left, top, right, bottom. */
    List<double[]> tags() {
        List<double[]> boxes = new ArrayList<>(prices);
        if (open != null) boxes.add(open.list());
        boxes.addAll(resting());
        return boxes;
    }

    /** The tags that stand among the prices as long as the mouse is elsewhere: left, top, right, bottom. */
    List<double[]> resting() {
        List<double[]> boxes = new ArrayList<>();
        for (Placed line : placed) if (line.tag() != null) boxes.add(line.tag());
        for (Edge edge : edges) boxes.add(edge.count());
        return boxes;
    }

    /** The box that counts the lines behind an edge, null without one; for tests. */
    double[] countAt(boolean top) {
        return edges.stream().filter(edge -> edge.top() == top).map(Edge::count).findFirst().orElse(null);
    }
}
