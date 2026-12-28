package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.domain.Candle;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/**
 * Recognised patterns in the price area of a chart.
 *
 * <p>A candlestick pattern is a small triangle at its last candle: below the low pointing up for
 * a bullish reading, above the high pointing down for a bearish one, a diamond above for a
 * neutral one, with the pattern's letters next to it while the candles are wide enough. A
 * formation is drawn through its real reference points with its name; while it is open its
 * lines are dashed, once confirmed they are solid and an arrow marks the confirming candle.
 * The running trend is a channel. Failed and expired formations are not drawn.
 *
 * <p>The matches are sorted once when they are set; a rendering pass only walks the visible
 * candles and the formations that reach into the window, so it costs next to nothing.
 */
public final class PatternLayer {
    private static final Font MARK = Font.font("System", 9);
    private static final Font NAME = Font.font("System", FontWeight.BOLD, 10.5);
    private static final Font TIP = Font.font("System", 11);

    /**
     * Geometry of one rendering pass.
     *
     * @param first index of the first visible candle
     * @param y     price to pixel
     */
    public record View(int first, int count, double left, double step, double top, double bottom, DoubleUnaryOperator y) {
        double x(int index) {
            return left + (index - first + 0.5) * step;
        }

        double right() {
            return left + count * step;
        }
    }

    private List<PatternMatch> matches = List.of();
    /** Candlestick matches by the index of their last candle; null where there is none. */
    private List<PatternMatch>[] marks = newArray(0);
    private List<PatternMatch> shapes = List.of();
    /** Name labels of the current pass as {x, baseline, width}. */
    private final List<double[]> labels = new ArrayList<>();
    private Color up = Color.web("#1f9d61");
    private Color down = Color.web("#d7433d");
    private Color neutral = Color.web("#3574f0");
    private Color text = Color.web("#1f2328");
    private Color tip = Color.WHITE;
    private Color tipBorder = Color.web("#a0a4ab");

    @SuppressWarnings("unchecked")
    private static List<PatternMatch>[] newArray(int size) {
        return new List[size];
    }

    public void setMatches(List<PatternMatch> values, int candleCount) {
        matches = values == null ? List.of() : List.copyOf(values);
        marks = newArray(candleCount);
        List<PatternMatch> drawn = new ArrayList<>();
        for (PatternMatch match : matches) {
            if (match.kind().category() == PatternCategory.CANDLE) {
                int index = match.endIndex();
                if (index < 0 || index >= candleCount) continue;
                if (marks[index] == null) marks[index] = new ArrayList<>(2);
                marks[index].add(match);
            } else if (match.alive() && match.endIndex() < candleCount) {
                drawn.add(match);
            }
        }
        shapes = drawn;
    }

    public List<PatternMatch> matches() {
        return matches;
    }

    public void setPalette(Color up, Color down, Color neutral, Color text, Color tip, Color tipBorder) {
        this.up = up;
        this.down = down;
        this.neutral = neutral;
        this.text = text;
        this.tip = tip;
        this.tipBorder = tipBorder;
    }

    private Color colour(PatternDirection direction) {
        return switch (direction) {
            case BULLISH -> up;
            case BEARISH -> down;
            case NEUTRAL -> neutral;
        };
    }

    // ── Picture ────────────────────────────────────────────────

    public void draw(GraphicsContext graphics, View view, List<Candle> candles) {
        if (matches.isEmpty() || view.count() <= 0) return;
        graphics.save();
        graphics.beginPath();
        graphics.rect(view.left(), view.top(), view.right() - view.left(), view.bottom() - view.top());
        graphics.clip();
        int last = Math.min(candles.size(), view.first() + view.count()) - 1;
        labels.clear();
        for (PatternMatch shape : shapes) {
            if (reach(shape, candles.size() - 1) < view.first() || shape.startIndex() > last) continue;
            if (shape.kind() == PatternKind.AUTO_TREND) drawChannel(graphics, view, shape);
            else drawFormation(graphics, view, shape, candles);
        }
        drawMarks(graphics, view, candles, last);
        graphics.setLineDashes((double[]) null);
        graphics.setLineWidth(1);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BASELINE);
        graphics.restore();
    }

    /** The last candle a shape is drawn to: where it was resolved, or the newest candle while it is open. */
    private static int reach(PatternMatch shape, int newest) {
        return shape.resolvedIndex() >= 0 ? shape.resolvedIndex() : newest;
    }

    private void drawChannel(GraphicsContext graphics, View view, PatternMatch trend) {
        Color colour = colour(trend.direction());
        PatternMatch.Line upper = trend.lines().get(0);
        PatternMatch.Line lower = trend.lines().get(trend.lines().size() - 1);
        double x0 = view.x(trend.startIndex());
        double x1 = view.x(trend.endIndex());
        graphics.setFill(colour.deriveColor(0, 1, 1, 0.07));
        graphics.fillPolygon(new double[] {x0, x1, x1, x0}, new double[] {view.y().applyAsDouble(upper.fromPrice()),
                view.y().applyAsDouble(upper.toPrice()), view.y().applyAsDouble(lower.toPrice()), view.y().applyAsDouble(lower.fromPrice())}, 4);
        for (PatternMatch.Line line : trend.lines()) {
            boolean middle = line.role() == PatternMatch.LineRole.MIDDLE;
            graphics.setStroke(colour.deriveColor(0, 1, 1, middle ? 0.45 : 0.8));
            graphics.setLineWidth(middle ? 1 : 1.3);
            graphics.setLineDashes(middle ? new double[] {4, 4} : null);
            graphics.strokeLine(x0, view.y().applyAsDouble(line.fromPrice()), x1, view.y().applyAsDouble(line.toPrice()));
        }
        graphics.setLineDashes((double[]) null);
    }

    private void drawFormation(GraphicsContext graphics, View view, PatternMatch shape, List<Candle> candles) {
        boolean confirmed = shape.confirmed();
        Color colour = colour(shape.direction());
        int reach = reach(shape, candles.size() - 1);
        double top = Double.POSITIVE_INFINITY;
        for (PatternMatch.Line line : shape.lines()) {
            boolean outline = line.role() == PatternMatch.LineRole.OUTLINE;
            // Borders and the trigger line run on to the candle that resolved the formation, an open one
            // at most half its own width further: a line far beyond its points says nothing.
            int limit = shape.endIndex() + Math.max(10, (shape.endIndex() - shape.startIndex()) / 2);
            int to = outline ? line.toIndex() : Math.max(line.toIndex(), Math.min(reach, limit));
            double y0 = view.y().applyAsDouble(line.fromPrice());
            double y1 = view.y().applyAsDouble(outline ? line.toPrice() : line.at(to));
            graphics.setStroke(colour.deriveColor(0, 1, 1, confirmed ? 0.95 : 0.7));
            graphics.setLineWidth(outline ? 1.6 : 1.2);
            graphics.setLineDashes(!confirmed || line.role() == PatternMatch.LineRole.TRIGGER ? new double[] {5, 4} : null);
            graphics.strokeLine(view.x(line.fromIndex()), y0, view.x(to), y1);
            top = Math.min(top, Math.min(y0, y1));
        }
        graphics.setLineDashes((double[]) null);
        graphics.setFont(MARK);
        graphics.setFill(colour);
        graphics.setTextAlign(TextAlignment.CENTER);
        for (PatternMatch.Point point : shape.points()) {
            double x = view.x(point.index());
            double y = view.y().applyAsDouble(point.price());
            top = Math.min(top, y);
            graphics.fillOval(x - 2.5, y - 2.5, 5, 5);
            if (point.label().isEmpty()) continue;
            boolean above = point.index() < candles.size() && point.price() >= candles.get(point.index()).high().doubleValue();
            graphics.setTextBaseline(above ? VPos.BOTTOM : VPos.TOP);
            graphics.fillText(point.label(), x, above ? y - 4 : y + 4);
        }
        if (confirmed && shape.resolvedIndex() < candles.size()) {
            // The candle that confirmed it: an arrow in the direction of the break at its close.
            double x = view.x(shape.resolvedIndex());
            double y = view.y().applyAsDouble(candles.get(shape.resolvedIndex()).close().doubleValue());
            double s = shape.direction() == PatternDirection.BEARISH ? 1 : -1;
            graphics.fillPolygon(new double[] {x - 5, x + 5, x}, new double[] {y, y, y + 8 * s}, 3);
        }
        graphics.setFont(NAME);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.BOTTOM);
        String name = shape.kind().label();
        double width = name.length() * 6.2;
        double x = Math.max(view.left() + 2, Math.min(view.right() - width, view.x(shape.startIndex())));
        double y = Math.max(view.top() + 12, top - 5);
        // Names never sit on top of each other: a taken spot moves the next name one line down.
        for (int tries = 0; tries < 8 && taken(x, y, width); tries++) y += 13;
        labels.add(new double[] {x, y, width});
        graphics.fillText(name, x, y);
    }

    private boolean taken(double x, double y, double width) {
        for (double[] label : labels) {
            if (Math.abs(label[1] - y) < 12 && x < label[0] + label[2] + 4 && label[0] < x + width + 4) return true;
        }
        return false;
    }

    private void drawMarks(GraphicsContext graphics, View view, List<Candle> candles, int last) {
        boolean letters = view.step() >= 14;
        double size = Math.max(3, Math.min(5, view.step() * 0.4));
        graphics.setFont(MARK);
        graphics.setTextAlign(TextAlignment.CENTER);
        for (int index = Math.max(0, view.first()); index <= last && index < marks.length; index++) {
            List<PatternMatch> here = marks[index];
            if (here == null) continue;
            Candle candle = candles.get(index);
            double x = view.x(index);
            // One mark per reading at a candle; several patterns of one reading share it.
            for (PatternDirection direction : PatternDirection.values()) {
                PatternMatch first = null;
                int count = 0;
                for (PatternMatch match : here) {
                    if (match.direction() != direction) continue;
                    if (first == null) first = match;
                    count++;
                }
                if (first == null) continue;
                graphics.setFill(colour(direction));
                String code = count > 1 ? first.kind().code() + "+" + (count - 1) : first.kind().code();
                if (direction == PatternDirection.BULLISH) {
                    double y = view.y().applyAsDouble(candle.low().doubleValue()) + 4;
                    graphics.fillPolygon(new double[] {x - size, x + size, x}, new double[] {y + size * 1.6, y + size * 1.6, y}, 3);
                    if (letters) {
                        graphics.setTextBaseline(VPos.TOP);
                        graphics.fillText(code, x, y + size * 1.6 + 1);
                    }
                } else {
                    double y = view.y().applyAsDouble(candle.high().doubleValue()) - 4;
                    if (direction == PatternDirection.BEARISH) {
                        graphics.fillPolygon(new double[] {x - size, x + size, x}, new double[] {y - size * 1.6, y - size * 1.6, y}, 3);
                    } else {
                        // A neutral shape sits above any bearish mark of the same candle.
                        y -= hasDirection(here, PatternDirection.BEARISH) ? size * 1.6 + (letters ? 12 : 3) : 0;
                        double h = size * 0.8;
                        graphics.fillPolygon(new double[] {x, x + h, x, x - h}, new double[] {y - 2 * h, y - h, y, y - h}, 4);
                    }
                    if (letters) {
                        graphics.setTextBaseline(VPos.BOTTOM);
                        graphics.fillText(code, x, y - size * 1.6 - 1);
                    }
                }
            }
        }
    }

    private static boolean hasDirection(List<PatternMatch> matches, PatternDirection direction) {
        for (PatternMatch match : matches) {
            if (match.direction() == direction) return true;
        }
        return false;
    }

    // ── Hover ──────────────────────────────────────────────────

    /** Names of what the candle under the mouse belongs to: its candlestick patterns and the formations that span it. */
    public List<String> describe(int index, int newest) {
        List<String> lines = new ArrayList<>();
        if (index < 0) return lines;
        if (index < marks.length && marks[index] != null) {
            for (PatternMatch match : marks[index]) lines.add(match.kind().label() + " · " + match.direction().label());
        }
        for (PatternMatch shape : shapes) {
            if (index < shape.startIndex() || index > reach(shape, newest)) continue;
            String line = shape.kind() == PatternKind.AUTO_TREND ? shape.note()
                    : shape.kind().label() + " · " + shape.direction().label() + " · " + shape.status().label();
            if (shape.kind() != PatternKind.AUTO_TREND && !shape.note().isEmpty()) line += " · " + shape.note();
            lines.add(line);
        }
        return lines;
    }

    /** A small box next to the mouse with the names from {@link #describe}; nothing when the candle has none. */
    public void drawHover(GraphicsContext graphics, View view, int index, int newest, double mouseX, double mouseY) {
        if (matches.isEmpty()) return;
        List<String> lines = describe(index, newest);
        if (lines.isEmpty()) return;
        if (lines.size() > 6) {
            int more = lines.size() - 5;
            lines = new ArrayList<>(lines.subList(0, 5));
            lines.add("+" + more + " weitere");
        }
        double width = 0;
        Text measure = new Text();
        measure.setFont(TIP);
        for (String line : lines) {
            measure.setText(line);
            width = Math.max(width, measure.getLayoutBounds().getWidth());
        }
        width += 14;
        double height = lines.size() * 15 + 8;
        double x = mouseX + 14 + width > view.right() ? mouseX - 14 - width : mouseX + 14;
        double y = Math.max(view.top() + 2, Math.min(view.bottom() - height - 2, mouseY + 14));
        graphics.setFill(tip.deriveColor(0, 1, 1, 0.94));
        graphics.fillRoundRect(x, y, width, height, 6, 6);
        graphics.setStroke(tipBorder);
        graphics.setLineWidth(1);
        graphics.strokeRoundRect(x + 0.5, y + 0.5, width - 1, height - 1, 6, 6);
        graphics.setFill(text);
        graphics.setFont(TIP);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.TOP);
        for (int k = 0; k < lines.size(); k++) graphics.fillText(lines.get(k), x + 7, y + 4 + k * 15);
        graphics.setTextBaseline(VPos.BASELINE);
    }
}
