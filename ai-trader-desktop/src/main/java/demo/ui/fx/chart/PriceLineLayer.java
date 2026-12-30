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
 * its right end and the price on the axis; a line outside the visible prices leaves its tag at the edge
 * it lies behind.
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
    /** Tags of lines outside the visible prices per edge; more are counted in one. */
    private static final int AT_EDGE = 3;

    /** A line and the price the user has brought it to. */
    record Moved(Shown shown, BigDecimal price) {
    }

    /** A line as the last pass drew it; {@code tag} is left, top, right, bottom. */
    private record Placed(Shown shown, double y, double[] tag, boolean outside) {
    }

    private List<Shown> lines = List.of();
    private final List<Placed> placed = new ArrayList<>();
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
        pointed = null;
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
        if (lines.isEmpty() || plot.priceBottom() - plot.top() < 3 * TAG_HEIGHT) return;
        List<Shown> shown = lines.stream().filter(line -> dragged == null || !same(line, dragged))
                .sorted(Comparator.comparing((Shown line) -> line.line().price()).reversed()).toList();
        List<double[]> boxes = new ArrayList<>(taken);
        List<Shown> above = new ArrayList<>();
        List<Shown> below = new ArrayList<>();
        for (Shown line : shown) {
            double y = plot.y(line.line().price().doubleValue());
            if (y < plot.top()) above.addFirst(line);
            else if (y > plot.priceBottom()) below.add(line);
            else {
                double[] tag = place(boxes, plot, y, tagWidth(line.line(), text(line.line())));
                placed.add(new Placed(line, y, tag, false));
            }
        }
        // First every line, then every tag: no line runs through the text of another one.
        for (Placed line : placed) stroke(graphics, plot, line.shown().line(), line.y(), 0.75, 1);
        for (Placed line : placed) {
            tag(graphics, plot, line.shown().line(), text(line.shown().line()), line.tag(), false, 1);
            if (axis.stream().noneMatch(other -> Math.abs(other - line.y()) < TAG_HEIGHT)) {
                axisLabel(graphics, plot, line.shown().line().price(), line.y(), colour(line.shown().line().kind(), plot.dark()));
                axis.add(line.y());
            }
        }
        edge(graphics, plot, above, plot.top() + TAG_HEIGHT / 2 + 1, boxes);
        edge(graphics, plot, below, plot.priceBottom() - TAG_HEIGHT / 2 - 1, boxes);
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
        } else if (pointed != null) {
            for (Placed line : placed) {
                if (!same(line.shown(), pointed)) continue;
                if (!line.outside()) stroke(graphics, plot, pointed.line(), line.y(), 1, 1.5);
                tag(graphics, plot, pointed.line(), line.outside() ? outsideText(pointed.line(), plot) : text(pointed.line()), line.tag(), true, 1);
            }
        }
        graphics.setFont(CandleChart.LABEL);
    }

    /** The nearest lines beyond an edge, side by side from the right; the rest as a number. */
    private void edge(GraphicsContext graphics, ChartPlot plot, List<Shown> lines, double y, List<double[]> boxes) {
        for (int i = 0; i < lines.size(); i++) {
            Shown shown = lines.get(i);
            boolean rest = i == AT_EDGE && lines.size() > AT_EDGE + 1;
            String text = rest ? "+" + (lines.size() - AT_EDGE) : outsideText(shown.line(), plot);
            double[] box = place(boxes, plot, y, rest ? width(text) + 10 : tagWidth(shown.line(), text));
            if (rest) {
                Line several = new Line("", Kind.IDEA, shown.line().price(), text, false);
                tag(graphics, plot, several, text, box, false, 0.8);
                return;
            }
            placed.add(new Placed(shown, y, box, true));
            tag(graphics, plot, shown.line(), text, box, false, 0.8);
        }
    }

    /** The first free place for a tag at this height, from the right edge leftwards. */
    private static double[] place(List<double[]> boxes, ChartPlot plot, double y, double width) {
        double top = Math.max(plot.top(), Math.min(plot.priceBottom() - TAG_HEIGHT, y - TAG_HEIGHT / 2));
        double right = plot.right() - 3;
        boolean moved = true;
        while (moved) {
            moved = false;
            for (double[] box : boxes) {
                boolean beside = box[3] <= top || box[1] >= top + TAG_HEIGHT || box[2] <= right - width || box[0] >= right;
                if (beside) continue;
                right = box[0] - 3;
                moved = true;
            }
            if (right - width < plot.left()) {
                right = plot.right() - 3;
                break;
            }
        }
        double[] tag = {right - width, top, right, top + TAG_HEIGHT};
        boxes.add(tag);
        return tag;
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

    /** Without its place on the axis a line has to say its price itself. */
    private static String outsideText(Line line, ChartPlot plot) {
        String price = format(line.price(), plot);
        String text = text(line);
        return text.contains(price) || text.contains(plain(line.price())) ? text : text + " " + price;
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
        Placed nearest = null;
        for (Placed line : placed) {
            if (x >= line.tag()[0] && x <= line.tag()[2] && y >= line.tag()[1] && y <= line.tag()[3]) return Optional.of(line.shown());
            if (line.outside() || Math.abs(line.y() - y) > GRAB) continue;
            if (nearest == null || Math.abs(line.y() - y) < Math.abs(nearest.y() - y)) nearest = line;
        }
        return Optional.ofNullable(nearest).map(Placed::shown);
    }

    /** The mouse moved without a button; returns whether it can take a line here. */
    boolean hover(double x, double y) {
        pointed = at(x, y).filter(shown -> shown.line().movable()).orElse(null);
        return pointed != null;
    }

    void leave() {
        pointed = null;
    }

    /** Takes a movable line under the mouse. */
    boolean press(double x, double y) {
        Shown found = at(x, y).filter(shown -> shown.line().movable()).orElse(null);
        if (found == null) return false;
        Placed place = placed.stream().filter(line -> line.shown() == found).findFirst().orElseThrow();
        dragged = found;
        draggedTo = found.line().price();
        grip = y - place.y();
        pointed = null;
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
        int decimals = Math.max(2, plot.format().getMaximumFractionDigits());
        double perPixel = (plot.maximum() - plot.minimum()) / Math.max(1, plot.priceBottom() - plot.top());
        BigDecimal step = BigDecimal.ONE.movePointLeft(decimals);
        int[] factors = {2, 5, 10};
        for (int i = 0; step.doubleValue() < perPixel && i < 60; i++) {
            BigDecimal unit = BigDecimal.ONE.movePointLeft(decimals - i / 3);
            step = unit.multiply(BigDecimal.valueOf(factors[i % 3]));
        }
        BigDecimal rounded = BigDecimal.valueOf(price).divide(step, 0, RoundingMode.HALF_UP).multiply(step);
        if (rounded.signum() <= 0) rounded = step;
        return rounded.setScale(Math.max(2, Math.min(decimals, Math.max(0, rounded.stripTrailingZeros().scale()))), RoundingMode.HALF_UP);
    }

    /** Where a line lies in the picture: the middle of its tag, null when it is not there; for tests and for pointing at it. */
    double[] tagOf(String id) {
        for (Placed line : placed) if (line.shown().line().id().equals(id)) return line.tag();
        return null;
    }
}
