package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.CandlePatterns;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternQuality;
import com.aresstack.aitrader.domain.Candle;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.DoubleUnaryOperator;

/**
 * Recognised patterns in the price area of a chart.
 *
 * <p>A candlestick pattern is a round marker with the pattern's picture at its last candle: below
 * the low for a bullish reading, above the high for a bearish or neutral one. Where the candles
 * are too narrow for it a dot stays. A formation is a small symbol of its shape on its highest
 * reference point; its lines are a breath at rest and become clear for the formations in whose
 * span the mouse is. The colour is the expected direction, grey while there is none. The line
 * tells the state: dashed while the formation is open, solid once confirmed, pale once it has
 * failed. The running trend is a faint band. Expired formations are not drawn. There are no
 * triangles or arrows in the picture.
 *
 * <p>The matches are sorted once when they are set; a rendering pass only walks the visible
 * candles and the formations that reach into the window, so it costs next to nothing.
 */
public final class PatternLayer {
    static final double GLYPH_WIDTH = 22;
    static final double GLYPH_HEIGHT = 12;
    /** Edge of a drawn icon from a file. */
    static final double ICON = 16;

    /** Which formations are drawn; candlestick marks and the trend channel are always there. */
    public enum Filter {
        ALL("all", "Alle Formationen"),
        CONFIRMED("confirmed", "Nur bestätigte"),
        OPEN("open", "Nur offene");

        private final String id;
        private final String label;

        Filter(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public String id() {
            return id;
        }

        public String label() {
            return label;
        }

        /** The filter with this id; everything for an unknown or missing one. */
        public static Filter byId(String id) {
            for (Filter filter : values()) {
                if (filter.id.equals(id)) return filter;
            }
            return ALL;
        }

        boolean shows(PatternMatch.Status status) {
            return switch (this) {
                case ALL -> status != PatternMatch.Status.EXPIRED;
                case CONFIRMED -> status == PatternMatch.Status.CONFIRMED;
                case OPEN -> status == PatternMatch.Status.FORMING;
            };
        }
    }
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
    private int candleCount;
    private Filter filter = Filter.ALL;
    /** True while the chart draws a line through the closes: the marks then sit at the close, not at high and low. */
    private boolean atClose;
    /** Candlestick matches by the index of their last candle; null where there is none. */
    private List<PatternMatch>[] marks = newArray(0);
    private List<PatternMatch> shapes = List.of();
    /** Symbols of the current pass as {x, top, width}. */
    private final List<double[]> labels = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private final List<Round> rounds = new ArrayList<>();
    /** The formation whose symbol the mouse is on, by {@link #key}; null when it is on none. */
    private String hovered;
    /** Where the box of the last mouse pass stood as {x, y, width, height}; null when none was drawn. */
    private double[] tipBox;

    /** The box of the last mouse pass as {x, y, width, height}, null when there was none; for tests. */
    public double[] tipBox() {
        return tipBox;
    }
    /** The formations that show their lines because of where the mouse is, by {@link #key}. */
    private final java.util.Set<String> active = new java.util.HashSet<>();
    private final java.util.Set<String> pinned = new java.util.HashSet<>();
    /** The pattern an advisor points at, by {@link #key}; null when none. It shows its lines like a pinned one. */
    private String presented;
    /** How strong the lines of a formation are that nothing points at; 0 leaves them out. */
    private double rest;
    private Color up = Color.web("#1f9d61");
    private Color down = Color.web("#d7433d");
    private Color text = Color.web("#1f2328");
    private Color tip = Color.WHITE;
    private Color tipBorder = Color.web("#a0a4ab");

    @SuppressWarnings("unchecked")
    private static List<PatternMatch>[] newArray(int size) {
        return new List[size];
    }

    public void setMatches(List<PatternMatch> values, int candleCount) {
        matches = values == null ? List.of() : List.copyOf(values);
        this.candleCount = candleCount;
        marks = newArray(candleCount);
        List<PatternMatch> drawn = new ArrayList<>();
        for (PatternMatch match : matches) {
            if (match.kind().category() == PatternCategory.CANDLE) {
                int index = match.endIndex();
                if (index < 0 || index >= candleCount) continue;
                if (marks[index] == null) marks[index] = new ArrayList<>(2);
                marks[index].add(match);
            } else if (match.endIndex() < candleCount && (match.kind() == PatternKind.AUTO_TREND ? match.alive() : filter.shows(match.status()))) {
                drawn.add(match);
            }
        }
        shapes = drawn;
    }

    public List<PatternMatch> matches() {
        return matches;
    }

    public Filter filter() {
        return filter;
    }

    /** Whether the series is drawn without highs and lows; candlestick marks then sit at the close. */
    public void setAtClose(boolean value) {
        atClose = value;
    }

    public void setFilter(Filter value) {
        filter = value == null ? Filter.ALL : value;
        setMatches(matches, candleCount);
    }

    public void setPalette(Color up, Color down, Color text, Color tip, Color tipBorder) {
        this.up = up;
        this.down = down;
        this.text = text;
        this.tip = tip;
        this.tipBorder = tipBorder;
    }

    private Color colour(PatternDirection direction) {
        return switch (direction) {
            case BULLISH -> up;
            case BEARISH -> down;
            case NEUTRAL -> text.deriveColor(0, 1, 1, 0.55);
        };
    }

    // ── Picture ────────────────────────────────────────────────

    /** A formation's symbol in the last pass: where it sits, so the mouse can find it. */
    private record Hit(double x, double y, double width, double height, PatternMatch match) {
        boolean contains(double px, double py) {
            return px >= x - 3 && px <= x + width + 3 && py >= y - 7 && py <= y + height + 3;
        }
    }

    /** What stays the same when the patterns are computed again: kind, span and the first reference point. */
    private static String key(PatternMatch match) {
        return match.kind().id() + ':' + match.startIndex() + ':' + match.endIndex();
    }

    private boolean revealed(PatternMatch match) {
        String key = key(match);
        return active.contains(key) || pinned.contains(key) || key.equals(presented);
    }

    /** The name a pattern keeps while the same candles are looked at again; how a tool refers to it. */
    public static String id(PatternMatch match) {
        return key(match);
    }

    /** The pattern of that {@link #id}, if it is among the current ones. */
    public java.util.Optional<PatternMatch> byId(String id) {
        return matches.stream().filter(match -> key(match).equals(id)).findFirst();
    }

    /**
     * An advisor points at a pattern: its lines are drawn as if the mouse were in it, until another one is
     * presented or {@code null} ends it. Nothing of what the user pinned or chose changes.
     */
    public void present(PatternMatch match) {
        presented = match == null ? null : key(match);
    }

    /**
     * Where a pattern lies in the picture as {left, top, right, bottom}: its candles from first to last and the
     * prices of its points and lines, or of its candles when it has none. Null when none of it is in view.
     */
    public double[] area(View view, PatternMatch match, List<Candle> candles) {
        if (candles.isEmpty() || view.count() <= 0) return null;
        int from = Math.max(0, match.startIndex());
        int to = Math.min(candles.size() - 1, match.kind().category() == PatternCategory.CANDLE
                ? match.endIndex() : reach(match, candles.size() - 1));
        if (to < view.first() || from > view.first() + view.count() - 1) return null;
        double top = Double.POSITIVE_INFINITY;
        double bottom = Double.NEGATIVE_INFINITY;
        for (PatternMatch.Point point : match.points()) {
            double y = view.y().applyAsDouble(point.price());
            top = Math.min(top, y);
            bottom = Math.max(bottom, y);
        }
        if (top == Double.POSITIVE_INFINITY) {
            for (int i = from; i <= to; i++) {
                top = Math.min(top, view.y().applyAsDouble(candles.get(i).high().doubleValue()));
                bottom = Math.max(bottom, view.y().applyAsDouble(candles.get(i).low().doubleValue()));
            }
        }
        double left = Math.max(view.left(), view.x(from) - view.step() / 2 - 6);
        double right = Math.min(view.right(), view.x(to) + view.step() / 2 + 6);
        // The symbol above the highest point belongs to the pattern.
        return new double[] {left, Math.max(view.top(), top - 12 - GLYPH_HEIGHT), right, Math.min(view.bottom(), bottom + 10)};
    }

    /**
     * The mouse moved. The formations that span the candle under it show their lines; on a symbol
     * only that symbol's formation does, which tells apart what overlaps. Returns true when the set
     * changed, so the picture has to be drawn again.
     *
     * @param index candle under the mouse, -1 when the mouse is not over the prices
     */
    public boolean point(int index, double x, double y, int newest) {
        String symbol = null;
        if (index >= 0) {
            for (Hit hit : hits) {
                if (hit.contains(x, y)) symbol = key(hit.match());
            }
        }
        java.util.Set<String> now = new java.util.HashSet<>();
        if (symbol != null) {
            now.add(symbol);
        } else if (index >= 0) {
            for (PatternMatch shape : shapes) {
                if (shape.kind() != PatternKind.AUTO_TREND && index >= shape.startIndex() && index <= reach(shape, newest)) now.add(key(shape));
            }
        }
        if (now.equals(active) && java.util.Objects.equals(symbol, hovered)) return false;
        active.clear();
        active.addAll(now);
        hovered = symbol;
        return true;
    }

    /** A click on a symbol keeps its formation's lines, another click lets them go; true when a symbol was hit. */
    public boolean click(double x, double y) {
        for (Hit hit : hits) {
            if (!hit.contains(x, y)) continue;
            String key = key(hit.match());
            if (!pinned.remove(key)) pinned.add(key);
            return true;
        }
        return false;
    }

    /**
     * The patterns whose symbol lies at this spot: a formation's symbol stands for one, a round candlestick
     * marker for all patterns of its candle. Empty beside every symbol; what a right-click asks about.
     */
    public List<PatternMatch> matchesAt(double x, double y) {
        for (Hit hit : hits) {
            if (hit.contains(x, y)) return List.of(hit.match());
        }
        Round round = roundAt(x, y);
        return round == null ? List.of() : List.copyOf(round.group());
    }

    /** Strength of a formation's lines under the mouse; the rest setting scales up to it. */
    private static final double CLEAR = 0.8;

    /**
     * How visible the lines of formations are while nothing points at them, in percent: 0 leaves
     * them out, 100 draws them as clearly as under the mouse.
     */
    public void setRestLines(int percent) {
        rest = CLEAR * Math.max(0, Math.min(100, percent)) / 100.0;
    }

    public int restLines() {
        return (int) Math.round(rest / CLEAR * 100);
    }

    /** How many formations show their lines now, by the mouse or kept by a click; for tests. */
    public int revealedCount() {
        java.util.Set<String> all = new java.util.HashSet<>(active);
        all.addAll(pinned);
        return all.size();
    }

    /** The formations whose lines are kept, as their symbols were clicked; for tests. */
    public int pinnedCount() {
        return pinned.size();
    }

    /** Where the symbol of a formation sits in the last pass as {x, y} of its centre; null when it has none. For tests. */
    public double[] symbolAt(PatternKind kind) {
        for (Hit hit : hits) {
            if (hit.match().kind() == kind) return new double[] {hit.x() + hit.width() / 2, hit.y() + hit.height() / 2};
        }
        return null;
    }

    /**
     * What lies behind the series: the faint band of the running trend and the lines of the
     * formations at rest, only a breath of their shape and without the trigger line, so the prices
     * stay readable. It does not depend on the mouse. The formations the mouse is in the span of, or
     * whose symbol was clicked, are drawn clearly by {@link #draw}.
     */
    public void drawBehind(GraphicsContext graphics, View view, List<Candle> candles) {
        if (matches.isEmpty() || view.count() <= 0) return;
        graphics.save();
        graphics.beginPath();
        graphics.rect(view.left(), view.top(), view.right() - view.left(), view.bottom() - view.top());
        graphics.clip();
        int last = Math.min(candles.size(), view.first() + view.count()) - 1;
        for (PatternMatch shape : shapes) {
            if (reach(shape, candles.size() - 1) < view.first() || shape.startIndex() > last) continue;
            if (shape.kind() == PatternKind.AUTO_TREND) drawChannel(graphics, view, shape);
            // Here every formation is at rest. The one the mouse points at is drawn clearly by draw(),
            // on the layer above the picture, so pointing never repaints the candles.
            else if (rest > 0 && shape.status() != PatternMatch.Status.FAILED) strokeLines(graphics, view, shape, candles.size() - 1, false);
        }
        graphics.setLineDashes((double[]) null);
        graphics.setLineWidth(1);
        graphics.restore();
    }

    /**
     * Everything of the patterns that answers the mouse: the clear lines of the formations pointed
     * at or kept, the symbols and the candlestick markers, which step back while one symbol is
     * pointed at. It is drawn on a layer of its own above the picture.
     */
    public void draw(GraphicsContext graphics, View view, List<Candle> candles) {
        hits.clear();
        rounds.clear();
        if (matches.isEmpty() || view.count() <= 0) return;
        graphics.save();
        graphics.beginPath();
        graphics.rect(view.left(), view.top(), view.right() - view.left(), view.bottom() - view.top());
        graphics.clip();
        int last = Math.min(candles.size(), view.first() + view.count()) - 1;
        labels.clear();
        for (PatternMatch shape : shapes) {
            if (reach(shape, candles.size() - 1) < view.first() || shape.startIndex() > last) continue;
            if (shape.kind() != PatternKind.AUTO_TREND && revealed(shape)) drawLines(graphics, view, shape, candles);
        }
        for (PatternMatch shape : shapes) {
            if (reach(shape, candles.size() - 1) < view.first() || shape.startIndex() > last) continue;
            if (shape.kind() != PatternKind.AUTO_TREND) drawSymbol(graphics, view, shape);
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

    /** The running trend: only a faint band in its colour, no lines. */
    private void drawChannel(GraphicsContext graphics, View view, PatternMatch trend) {
        Color colour = colour(trend.direction());
        PatternMatch.Line upper = trend.lines().get(0);
        PatternMatch.Line lower = trend.lines().get(trend.lines().size() - 1);
        double x0 = view.x(trend.startIndex());
        double x1 = view.x(trend.endIndex());
        graphics.setFill(colour.deriveColor(0, 1, 1, 0.045));
        graphics.fillPolygon(new double[] {x0, x1, x1, x0}, new double[] {view.y().applyAsDouble(upper.fromPrice()),
                view.y().applyAsDouble(upper.toPrice()), view.y().applyAsDouble(lower.toPrice()), view.y().applyAsDouble(lower.fromPrice())}, 4);
    }

    /** The lines, reference points and confirming arrow of a formation that was asked for. */
    private void drawLines(GraphicsContext graphics, View view, PatternMatch shape, List<Candle> candles) {
        boolean shown = revealed(shape);
        boolean failed = shape.status() == PatternMatch.Status.FAILED;
        if (!shown && (failed || rest <= 0)) return;
        strokeLines(graphics, view, shape, candles.size() - 1, shown);
        if (!shown || failed) return;
        graphics.setFill(colour(shape.direction()));
        for (PatternMatch.Point point : shape.points()) {
            graphics.fillOval(view.x(point.index()) - 2, view.y().applyAsDouble(point.price()) - 2, 4, 4);
        }
    }

    /** The symbol of a formation on its highest reference point; all that is drawn of it at rest. */
    private void drawSymbol(GraphicsContext graphics, View view, PatternMatch shape) {
        boolean failed = shape.status() == PatternMatch.Status.FAILED;
        Color colour = colour(shape.direction());
        double anchor = view.x(shape.startIndex());
        double peak = Double.POSITIVE_INFINITY;
        for (PatternMatch.Point point : shape.points()) {
            double y = view.y().applyAsDouble(point.price());
            if (y < peak) {
                peak = y;
                anchor = view.x(point.index());
            }
        }
        if (peak == Double.POSITIVE_INFINITY) return;
        double x = Math.max(view.left() + 4, Math.min(view.right() - GLYPH_WIDTH - 4, anchor - GLYPH_WIDTH / 2));
        double y = Math.max(view.top() + 8, peak - 9 - GLYPH_HEIGHT);
        if (failed) {
            // What is over keeps its symbol only where there is room.
            if (taken(x, y, GLYPH_WIDTH)) return;
        } else {
            // Symbols never sit on top of each other: a taken spot moves the next one to the right.
            for (int tries = 0; tries < 8 && taken(x, y, GLYPH_WIDTH); tries++) x += GLYPH_WIDTH + 6;
        }
        labels.add(new double[] {x, y, GLYPH_WIDTH});
        hits.add(new Hit(x, y, GLYPH_WIDTH, GLYPH_HEIGHT, shape));
        boolean shown = revealed(shape);
        // While one formation shows its lines the other symbols step back.
        double strength = shown ? 1 : (hovered != null ? 0.35 : failed ? 0.4 : 0.8);
        drawGlyph(graphics, shape, x, y, colour.deriveColor(0, 1, 1, strength), !failed || shown);
        if (pinned.contains(key(shape))) {
            // Kept by a click: a line under the symbol.
            graphics.setStroke(colour);
            graphics.setLineWidth(1.5);
            graphics.setLineDashes((double[]) null);
            graphics.strokeLine(x, y + GLYPH_HEIGHT + 4.5, x + GLYPH_WIDTH, y + GLYPH_HEIGHT + 4.5);
        }
    }

    /**
     * The lines of a formation in the style of its state: dashed while open, solid once confirmed,
     * pale once failed. One that is not pointed at is drawn faintly and without its trigger line.
     */
    private void strokeLines(GraphicsContext graphics, View view, PatternMatch shape, int newest, boolean shown) {
        boolean open = shape.status() == PatternMatch.Status.FORMING;
        boolean failed = shape.status() == PatternMatch.Status.FAILED;
        Color colour = colour(shape.direction());
        int reach = reach(shape, newest);
        for (PatternMatch.Line line : shape.lines()) {
            boolean outline = line.role() == PatternMatch.LineRole.OUTLINE;
            boolean trigger = line.role() == PatternMatch.LineRole.TRIGGER;
            if (trigger && !shown) continue;
            // Borders and the trigger line run on to the candle that resolved the formation, an open one
            // at most half its own width further: a line far beyond its points says nothing.
            int limit = shape.endIndex() + Math.max(10, (shape.endIndex() - shape.startIndex()) / 2);
            int to = outline ? line.toIndex() : Math.max(line.toIndex(), Math.min(reach, limit));
            double y0 = view.y().applyAsDouble(line.fromPrice());
            double y1 = view.y().applyAsDouble(outline ? line.toPrice() : line.at(to));
            graphics.setStroke(colour.deriveColor(0, 1, 1, !shown ? rest : failed ? 0.35 : trigger ? 0.5 : CLEAR));
            graphics.setLineWidth(failed ? 1 : outline ? 1.6 : 1.2);
            // The trigger is the finer, dotted line; the shape itself is dashed until confirmed.
            graphics.setLineDashes(trigger && open ? new double[] {2, 4} : open ? new double[] {6, 4} : null);
            graphics.strokeLine(view.x(line.fromIndex()), y0, view.x(to), y1);
        }
        graphics.setLineDashes((double[]) null);
    }

    private boolean taken(double x, double y, double width) {
        for (double[] label : labels) {
            if (Math.abs(label[1] - y) < GLYPH_HEIGHT + 4 && x < label[0] + label[2] + 4 && label[0] < x + width + 4) return true;
        }
        return false;
    }

    // ── Symbols ────────────────────────────────────────────────

    /**
     * The shape of a formation as strokes in a unit box, x to the right and y upwards: each array is
     * one polyline of x, y pairs. Plain line drawings: the borders with the price swinging between
     * them for wedges and triangles, the tops and bottoms themselves for the others.
     */
    static double[][] glyph(PatternMatch match) {
        return glyph(match.kind(), match.note(), match.direction());
    }

    static double[][] glyph(PatternKind kind, String note, PatternDirection direction) {
        double[][] strokes = switch (kind) {
            case DOUBLE_TOP, DOUBLE_BOTTOM -> new double[][] {{0, 0, .25, 1, .5, .4, .75, 1, 1, 0}};
            case TRIPLE_TOP, TRIPLE_BOTTOM -> new double[][] {{0, 0, .17, 1, .33, .4, .5, 1, .67, .4, .83, 1, 1, 0}};
            case HEAD_AND_SHOULDERS, INVERTED_HEAD_AND_SHOULDERS ->
                    new double[][] {{0, 0, .17, .6, .33, .2, .5, 1, .67, .2, .83, .6, 1, 0}};
            case RISING_WEDGE -> new double[][] {{0, .45, 1, 1}, {0, 0, 1, .8}, {.08, .06, .28, .6, .42, .34, .62, .79, .74, .59}};
            case FALLING_WEDGE -> new double[][] {{0, 1, 1, .2}, {0, .55, 1, 0}, {.08, .94, .28, .4, .42, .66, .62, .21, .74, .41}};
            case TRIANGLE -> note.startsWith("auf")
                    ? new double[][] {{0, 1, 1, 1}, {0, 0, 1, .8}, {.1, 1, .25, .2, .45, 1, .58, .46, .75, 1}}
                    : note.startsWith("ab")
                    ? new double[][] {{0, 1, 1, .2}, {0, 0, 1, 0}, {.1, 0, .25, .8, .45, 0, .58, .54, .75, 0}}
                    : new double[][] {{0, 1, 1, .58}, {0, 0, 1, .42}, {0, 1, .22, .09, .42, .82, .58, .24, .74, .69}};
            case RECTANGLE -> new double[][] {{0, 1, 1, 1}, {0, 0, 1, 0}, {.08, 0, .28, 1, .5, 0, .72, 1, .92, 0}};
            case BULLISH_FLAG, BEARISH_FLAG -> new double[][] {{.1, 0, .1, 1}, {.1, 1, 1, .78, 1, .4, .1, .62}};
            case BULLISH_PENNANT, BEARISH_PENNANT -> new double[][] {{.1, 0, .1, 1}, {.1, 1, 1, .74, .1, .5}};
            case CUP_AND_HANDLE, INVERTED_CUP_AND_HANDLE -> cup();
            case ELLIOTT_WAVE -> new double[][] {{0, 0, .2, .45, .35, .25, .65, .85, .8, .6, 1, 1}};
            case AUTO_TREND -> new double[][] {{0, .1, 1, .9}};
            default -> new double[0][];
        };
        boolean mirrored = switch (kind) {
            case DOUBLE_BOTTOM, TRIPLE_BOTTOM, INVERTED_HEAD_AND_SHOULDERS, BEARISH_FLAG, BEARISH_PENNANT, INVERTED_CUP_AND_HANDLE -> true;
            case ELLIOTT_WAVE, AUTO_TREND -> direction == PatternDirection.BEARISH;
            default -> false;
        };
        if (!mirrored) return strokes;
        double[][] flipped = new double[strokes.length][];
        for (int k = 0; k < strokes.length; k++) {
            flipped[k] = strokes[k].clone();
            for (int i = 1; i < flipped[k].length; i += 2) flipped[k][i] = 1 - flipped[k][i];
        }
        return flipped;
    }

    /** A round bowl over three quarters of the width and a small dip after it. */
    private static double[][] cup() {
        int steps = 12;
        double[] stroke = new double[2 * (steps + 1) + 6];
        for (int k = 0; k <= steps; k++) {
            double t = -1 + 2.0 * k / steps;
            stroke[2 * k] = 0.36 * (t + 1);
            stroke[2 * k + 1] = 1 - Math.sqrt(Math.max(0, 1 - t * t));
        }
        int at = 2 * (steps + 1);
        stroke[at] = .8;
        stroke[at + 1] = .68;
        stroke[at + 2] = .88;
        stroke[at + 3] = .64;
        stroke[at + 4] = 1;
        stroke[at + 5] = .95;
        return new double[][] {stroke};
    }

    private void drawGlyph(GraphicsContext graphics, PatternMatch match, double x, double y, Color colour, boolean plate) {
        java.util.Optional<PatternIcons.Icon> icon = PatternIcons.of(match.kind());
        if (plate) {
            // A little of the box colour behind it, so the symbol stays readable on top of candles.
            graphics.setFill(tip.deriveColor(0, 1, 1, 0.6));
            graphics.fillRoundRect(x - 3, y - (icon.isPresent() ? 7 : 3), GLYPH_WIDTH + 6, GLYPH_HEIGHT + (icon.isPresent() ? 10 : 6), 5, 5);
        }
        if (icon.isPresent()) {
            // A drawn icon is square; it stands on the same base line as the plain shape would.
            icon.get().draw(graphics, x + (GLYPH_WIDTH - ICON) / 2, y + GLYPH_HEIGHT - ICON, ICON, colour);
            return;
        }
        graphics.setStroke(colour);
        graphics.setLineWidth(1.3);
        graphics.setLineDashes((double[]) null);
        for (double[] stroke : glyph(match)) {
            int n = stroke.length / 2;
            double[] xs = new double[n];
            double[] ys = new double[n];
            for (int i = 0; i < n; i++) {
                xs[i] = x + stroke[2 * i] * GLYPH_WIDTH;
                ys[i] = y + (1 - stroke[2 * i + 1]) * GLYPH_HEIGHT;
            }
            graphics.strokePolyline(xs, ys, n);
        }
    }

    /** One candlestick mark of a pass: the leading pattern of one reading at one candle. */
    private record Mark(double x, double y, PatternDirection direction, PatternMatch lead, boolean rare, double size, boolean lifted,
                        List<PatternMatch> group) {
    }

    /** A round candlestick marker of the last pass and the patterns it stands for, so the mouse can find it. */
    private record Round(double x, double y, double radius, List<PatternMatch> group) {
    }

    /** The round marker under the mouse, the nearest one where several lie close; null when it is on none. */
    private Round roundAt(double x, double y) {
        Round best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (Round round : rounds) {
            double distance = Math.hypot(round.x() - x, round.y() - y);
            if (distance <= round.radius() + 1 && distance < nearest) {
                nearest = distance;
                best = round;
            }
        }
        return best;
    }

    /** Centres of the round candlestick markers of the last pass as {x, y}; for tests. */
    public List<double[]> roundMarkers() {
        List<double[]> centres = new ArrayList<>();
        for (Round round : rounds) centres.add(new double[] {round.x(), round.y()});
        return centres;
    }

    /** What the round marker at this spot stands for, as the box names it; empty when there is none. For tests. */
    public List<String> describeMarker(double x, double y) {
        List<String> lines = new ArrayList<>();
        Round round = roundAt(x, y);
        if (round != null) {
            round.group().forEach(match -> lines.add(line(match)));
            if (round.group().size() == 1) lines.addAll(below(round.group().get(0), marks.length - 1));
        }
        return lines;
    }

    private void drawMarks(GraphicsContext graphics, View view, List<Candle> candles, int last) {
        boolean wide = view.step() >= 7;
        double size = Math.max(3, Math.min(5, view.step() * 0.4));
        List<Mark> found = new ArrayList<>();
        for (int index = Math.max(0, view.first()); index <= last && index < marks.length; index++) {
            List<PatternMatch> here = marks[index];
            if (here == null) continue;
            Candle candle = candles.get(index);
            double x = view.x(index);
            double high = atClose ? candle.close().doubleValue() : candle.high().doubleValue();
            double low = atClose ? candle.close().doubleValue() : candle.low().doubleValue();
            // One mark per reading at a candle; several patterns of one reading share it.
            for (PatternDirection direction : PatternDirection.values()) {
                PatternMatch first = null;
                boolean rare = false;
                List<PatternMatch> group = new ArrayList<>(2);
                for (PatternMatch match : here) {
                    if (match.direction() != direction) continue;
                    group.add(match);
                    // The pattern that says most leads: a rare one before the everyday single-candle shapes.
                    if (first == null || (first.kind().frequent() && !match.kind().frequent())) first = match;
                    rare |= !match.kind().frequent();
                }
                if (first == null) continue;
                // Everyday shapes (doji, spinning top, ...) are small and pale, so the rarer patterns stand out.
                double s = rare ? size : size * 0.6;
                double y = direction == PatternDirection.BULLISH ? view.y().applyAsDouble(low) + 4 : view.y().applyAsDouble(high) - 4;
                // The leading pattern first, as the marker shows its picture.
                group.remove(first);
                group.add(0, first);
                found.add(new Mark(x, y, direction, first, rare, s,
                        direction == PatternDirection.NEUTRAL && hasDirection(here, PatternDirection.BEARISH), group));
            }
        }
        // The round marker with the pattern's picture, where there is room for it. Narrow candles (a whole
        // day in minutes) get one only for the rarer patterns and well apart; zooming in brings the rest.
        double radius = wide ? Math.min(13, Math.max(9, view.step() * 0.6)) : 7.5;
        double apart = wide ? 2 * radius + 2 : 34;
        List<Mark> order = new ArrayList<>(found);
        order.sort((a, b) -> a.rare() != b.rare() ? (a.rare() ? -1 : 1)
                : Integer.compare(CandlePatterns.bars(b.lead().kind()), CandlePatterns.bars(a.lead().kind())));
        List<double[]> placed = new ArrayList<>();
        java.util.Set<Mark> round = new java.util.HashSet<>();
        rounds.clear();
        for (Mark mark : order) {
            if (!wide && !mark.rare()) continue;
            java.util.Optional<PatternIcons.Icon> icon = PatternIcons.of(mark.lead().kind());
            if (icon.isEmpty()) continue;
            boolean below = mark.direction() == PatternDirection.BULLISH;
            // Its position says the direction, so it needs no pointer: below the candle bullish, above bearish.
            double offset = 2 + radius + (mark.lifted() ? 2 * radius + 2 : 0);
            double cy = below ? mark.y() + offset : mark.y() - offset;
            // With wide candles a taken spot moves the marker one place further out, so every pattern gets one.
            boolean free = false;
            for (int level = 0; level < (wide ? 4 : 1) && !free; level++) {
                free = true;
                for (double[] other : placed) {
                    if (Math.abs(other[0] - mark.x()) < apart && Math.abs(other[1] - cy) < 2 * radius + 2) {
                        free = false;
                        break;
                    }
                }
                if (!free && wide) cy += below ? 2 * radius + 3 : -(2 * radius + 3);
            }
            if (!free) continue;
            placed.add(new double[] {mark.x(), cy});
            round.add(mark);
            rounds.add(new Round(mark.x(), cy, radius, mark.group()));
            Color colour = colour(mark.direction());
            double dim = hovered != null ? 0.45 : 1;
            graphics.setFill(tip.deriveColor(0, 1, 1, 0.92 * dim));
            graphics.fillOval(mark.x() - radius, cy - radius, 2 * radius, 2 * radius);
            graphics.setFill(colour.deriveColor(0, 1, 1, 0.2 * dim));
            graphics.fillOval(mark.x() - radius, cy - radius, 2 * radius, 2 * radius);
            graphics.setStroke(colour.deriveColor(0, 1, 1, (mark.rare() ? 0.9 : 0.5) * dim));
            graphics.setLineWidth(1);
            graphics.setLineDashes((double[]) null);
            graphics.strokeOval(mark.x() - radius, cy - radius, 2 * radius, 2 * radius);
            double edge = radius * 1.35;
            icon.get().draw(graphics, mark.x() - edge / 2, cy - edge / 2, edge, colour.deriveColor(0, 1, 1, dim));
        }
        // Where there is no room for the round marker (a whole day in minutes) a dot stays at the candle,
        // so no pattern disappears; the box names it.
        for (Mark mark : found) {
            if (round.contains(mark)) continue;
            double r = mark.rare() ? 2 : 1.5;
            double y = mark.direction() == PatternDirection.BULLISH ? mark.y() + r : mark.y() - r - (mark.lifted() ? 2 * r + 2 : 0);
            graphics.setFill(colour(mark.direction()).deriveColor(0, 1, 1, (mark.rare() ? 0.9 : 0.5) * (hovered != null ? 0.45 : 1)));
            graphics.fillOval(mark.x() - r, y - r, 2 * r, 2 * r);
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
        for (PatternMatch match : at(index, newest)) lines.add(line(match));
        return lines;
    }

    private List<PatternMatch> at(int index, int newest) {
        List<PatternMatch> here = new ArrayList<>();
        if (index < 0) return here;
        if (index < marks.length && marks[index] != null) here.addAll(marks[index]);
        for (PatternMatch shape : shapes) {
            if (index >= shape.startIndex() && index <= reach(shape, newest)) here.add(shape);
        }
        return here;
    }

    /** As short as it gets: the name, for a formation its state and how cleanly it is shaped. The colour of the symbol is the direction. */
    private static String line(PatternMatch match) {
        if (match.kind() == PatternKind.AUTO_TREND) return match.note();
        if (match.kind().category() == PatternCategory.CANDLE) return match.kind().label();
        String line = match.kind().label() + " · " + match.status().label();
        OptionalInt quality = PatternQuality.score(match);
        // Without a space before the sign, on the user's wish: figure and word read like a unit.
        return quality.isPresent() ? line + " · " + quality.getAsInt() + "% Übereinstimmung" : line;
    }

    /**
     * What confirms an open formation, with the price as it stands at the newest candle; empty for
     * one that is resolved or has no confirmation.
     */
    static String trigger(PatternMatch match, int newest) {
        if (match.status() != PatternMatch.Status.FORMING) return "";
        PatternMatch.Line trigger = null, upper = null, lower = null;
        for (PatternMatch.Line line : match.lines()) {
            if (line.role() == PatternMatch.LineRole.TRIGGER) trigger = line;
            else if (line.role() == PatternMatch.LineRole.BOUNDARY) {
                if (upper == null) upper = line;
                else lower = line;
            }
        }
        if (trigger != null && match.direction() != PatternDirection.NEUTRAL) {
            return "Bestätigt bei Schluss " + (match.direction() == PatternDirection.BULLISH ? "über " : "unter ") + price(trigger.at(newest));
        }
        if (upper == null || lower == null) return "";
        return switch (match.kind()) {
            case RISING_WEDGE -> "Bestätigt bei Schluss unter " + price(lower.at(newest));
            case FALLING_WEDGE -> "Bestätigt bei Schluss über " + price(upper.at(newest));
            default -> "Bestätigt bei Schluss über " + price(upper.at(newest)) + " oder unter " + price(lower.at(newest));
        };
    }

    private static String price(double value) {
        return String.format(java.util.Locale.GERMANY, "%,.2f", value);
    }

    /** One short line with what else is known about a pattern, for the box at its symbol; empty for nothing. */
    private java.util.function.Function<PatternMatch, String> remark = match -> "";

    public void setRemark(java.util.function.Function<PatternMatch, String> line) {
        remark = line == null ? match -> "" : line;
    }

    /** What stands below the name in the box at the symbol of a single pattern: what would confirm it, and the remark. */
    private List<String> below(PatternMatch match, int newest) {
        List<String> lines = new ArrayList<>();
        String trigger = trigger(match, newest);
        if (!trigger.isEmpty()) lines.add(trigger);
        String more = remark.apply(match);
        if (more != null && !more.isEmpty()) lines.add(more);
        return lines;
    }

    /** What the symbol under the mouse stands for: its line as in the box by time, and what stands below it. For tests too. */
    public List<String> describeSymbol(int newest) {
        List<String> lines = new ArrayList<>();
        for (Hit hit : hits) {
            if (!key(hit.match()).equals(hovered)) continue;
            lines.add(line(hit.match()));
            lines.addAll(below(hit.match(), newest));
            break;
        }
        return lines;
    }

    /**
     * A small box next to the mouse. On a formation's symbol it names that formation and what would
     * confirm it; anywhere else it names what {@link #describe} finds at the candle, each with its
     * symbol. It draws no lines: those belong to the picture and come with the symbol.
     *
     * @param legend height of the legend at the top, which the box leaves free
     */
    public void drawHover(GraphicsContext graphics, View view, int index, int newest, double mouseX, double mouseY, double legend) {
        if (matches.isEmpty()) return;
        List<PatternMatch> here;
        List<String> extra = List.of();
        // The symbol or round marker the mouse is on as {left, top, right, bottom}; null when it is on none.
        double[] anchor = null;
        if (hovered != null) {
            here = new ArrayList<>();
            for (Hit hit : hits) {
                if (key(hit.match()).equals(hovered)) {
                    here.add(hit.match());
                    anchor = new double[] {hit.x() - 3, hit.y() - 7, hit.x() + hit.width() + 3, hit.y() + hit.height() + 3};
                    break;
                }
            }
        } else {
            // On a round candlestick marker only what that marker stands for; anywhere else the whole list.
            Round round = roundAt(mouseX, mouseY);
            here = round != null ? round.group() : at(index, newest);
            if (round != null) {
                double r = round.radius() + 1;
                anchor = new double[] {round.x() - r, round.y() - r, round.x() + r, round.y() + r};
            }
        }
        tipBox = null;
        if (here.isEmpty()) return;
        // Only a symbol of its own has room for more; the list by time stays a list of names.
        if (anchor != null && here.size() == 1) extra = below(here.get(0), newest);
        int shown = here.size() > 6 ? 5 : here.size();
        List<String> lines = new ArrayList<>();
        for (int k = 0; k < shown; k++) lines.add(line(here.get(k)));
        if (shown < here.size()) lines.add("+" + (here.size() - shown));
        lines.addAll(extra);
        double width = 0;
        Text measure = new Text();
        measure.setFont(TIP);
        for (String line : lines) {
            measure.setText(line);
            width = Math.max(width, measure.getLayoutBounds().getWidth());
        }
        double indent = GLYPH_WIDTH + 8;
        width += 14 + indent;
        double height = lines.size() * 16 + 8;
        double x, y;
        if (anchor != null) {
            // On a symbol the box belongs to that one symbol: right at the mouse, under the symbol (above it where
            // there is no room below), so it covers neither the symbol nor leaves the picture.
            double right = graphics.getCanvas().getWidth() - 4, bottom = graphics.getCanvas().getHeight() - 4;
            x = mouseX + 12;
            if (x + width > right) x = mouseX - 12 - width;
            x = Math.max(4, Math.min(x, right - width));
            y = anchor[3] + 6;
            if (y + height > bottom) y = anchor[1] - 6 - height;
            y = Math.max(4, y);
        } else {
            // The list that is there almost all the time stands in the top corner away from the mouse.
            x = mouseX > (view.left() + view.right()) / 2 ? view.left() + 8 : view.right() - width - 8;
            y = view.top() + 8 + legend;
        }
        tipBox = new double[] {x, y, width, height};
        graphics.setLineDashes((double[]) null);
        graphics.setFill(tip.deriveColor(0, 1, 1, 0.94));
        graphics.fillRoundRect(x, y, width, height, 6, 6);
        graphics.setStroke(tipBorder);
        graphics.setLineWidth(1);
        graphics.strokeRoundRect(x + 0.5, y + 0.5, width - 1, height - 1, 6, 6);
        graphics.setFont(TIP);
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.TOP);
        for (int k = 0; k < lines.size(); k++) {
            double rowY = y + 4 + k * 16;
            if (k < shown) {
                PatternMatch match = here.get(k);
                Color colour = colour(match.direction());
                java.util.Optional<PatternIcons.Icon> icon = PatternIcons.of(match.kind());
                if (icon.isPresent()) {
                    icon.get().draw(graphics, x + 7 + (GLYPH_WIDTH - 14) / 2, rowY + 1, 14, colour);
                } else if (match.kind().category() == PatternCategory.CANDLE) {
                    double cx = x + 7 + GLYPH_WIDTH / 2, cy = rowY + 8;
                    double s = match.direction() == PatternDirection.BEARISH ? 1 : -1;
                    graphics.setFill(colour);
                    if (match.direction() == PatternDirection.NEUTRAL) {
                        graphics.fillPolygon(new double[] {cx, cx + 4, cx, cx - 4}, new double[] {cy - 4, cy, cy + 4, cy}, 4);
                    } else {
                        graphics.fillPolygon(new double[] {cx - 4, cx + 4, cx}, new double[] {cy - 3 * s, cy - 3 * s, cy + 4 * s}, 3);
                    }
                } else {
                    drawGlyph(graphics, match, x + 7, rowY + 3, colour, false);
                }
            }
            graphics.setFill(text);
            graphics.fillText(lines.get(k), x + 7 + indent, rowY);
        }
        graphics.setLineWidth(1);
        graphics.setTextBaseline(VPos.BASELINE);
    }
}
