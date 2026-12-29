package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.domain.Candle;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Highlights in a chart: all patterns of a kind glow in one neon colour, so they stand out without covering
 * the prices. An advisor sets a highlight to talk about "the turquoise ones" and takes it away again; the
 * user removes one with a right click.
 *
 * <p>A highlight names kinds of pattern, not single finds: the patterns are looked for again with every
 * new candle, and what is found then glows. It is independent of which patterns the chart itself shows, so
 * it also glows where the user has hidden the patterns. Nothing of it is saved.
 */
public final class GlowLayer {
    /**
     * The colours a highlight takes in turn, by their German name. They keep away from the green and red of
     * the candles; the first is a light turquoise with more blue than the candle green.
     */
    public static final Map<String, String> NEON = neon();
    private static final Map<String, String> OTHER_NAMES = Map.ofEntries(Map.entry("turquoise", "Türkis"), Map.entry("cyan", "Türkis"),
            Map.entry("tuerkis", "Türkis"), Map.entry("magenta", "Pink"), Map.entry("rosa", "Pink"), Map.entry("yellow", "Gelb"),
            Map.entry("purple", "Violett"), Map.entry("violet", "Violett"), Map.entry("lila", "Violett"), Map.entry("blue", "Blau"),
            Map.entry("lime", "Limette"), Map.entry("white", "Weiß"), Map.entry("weiss", "Weiß"));
    /** How long a new highlight takes to light up, in nanoseconds. */
    private static final long LIGHT_UP = 600_000_000L;

    /**
     * One highlight.
     *
     * @param id       short name a tool refers to, e.g. h2
     * @param label    what glows, in the user's language, e.g. "Kopf-Schulter"
     * @param colour   name of the colour as the advisor says it, e.g. "Türkis"; the web colour where it has no name
     * @param paint    the colour itself
     * @param kinds    the kinds of pattern that glow
     * @param only     the one pattern that glows ({@link PatternLayer#id}); null for all of the kinds
     * @param excluded patterns the user took out of the highlight
     * @param since    when it was set, for lighting up
     */
    public record Highlight(String id, String label, String colour, Color paint, Set<PatternKind> kinds, String only,
                            Set<String> excluded, long since) {
        boolean covers(PatternMatch match) {
            if (!kinds.contains(match.kind())) return false;
            String key = PatternLayer.id(match);
            return (only == null || only.equals(key)) && !excluded.contains(key);
        }
    }

    /** A glowing pattern of the last pass: its box and, for a formation, its line pieces as {x0, y0, x1, y1}. */
    private record Hit(Highlight highlight, PatternMatch match, double left, double top, double right, double bottom, List<double[]> pieces) {
        boolean contains(double x, double y) {
            if (x < left - 6 || x > right + 6 || y < top - 6 || y > bottom + 6) return false;
            if (pieces.isEmpty()) return true;
            for (double[] piece : pieces) {
                if (distance(x, y, piece) <= 7) return true;
            }
            return false;
        }
    }

    /** What a right click found: the highlight and the one pattern under the mouse. */
    public record Found(Highlight highlight, String pattern) {
    }

    private final List<Highlight> highlights = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private List<PatternMatch> matches = List.of();
    private boolean dark;
    private int counter;

    private static Map<String, String> neon() {
        Map<String, String> colours = new LinkedHashMap<>();
        colours.put("Türkis", "#1fe0ff");
        colours.put("Pink", "#ff4fd8");
        colours.put("Gelb", "#ffe14a");
        colours.put("Violett", "#b06bff");
        colours.put("Orange", "#ff9a2e");
        colours.put("Blau", "#4f8cff");
        colours.put("Limette", "#c4ff3c");
        colours.put("Weiß", "#ffffff");
        return colours;
    }

    /**
     * The colour a word stands for: one of {@link #NEON} by its German or English name, or a web colour
     * {@code #rrggbb}. Empty for anything else.
     */
    public static Optional<Map.Entry<String, String>> colour(String word) {
        String wanted = word == null ? "" : word.strip();
        if (wanted.matches("#[0-9a-fA-F]{6}")) {
            String hex = wanted.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, String> entry : NEON.entrySet()) {
                if (entry.getValue().equals(hex)) return Optional.of(entry);
            }
            return Optional.of(Map.entry(hex, hex));
        }
        String name = OTHER_NAMES.getOrDefault(wanted.toLowerCase(Locale.ROOT), wanted);
        for (Map.Entry<String, String> entry : NEON.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) return Optional.of(entry);
        }
        return Optional.empty();
    }

    /** The first colour of {@link #NEON} that no highlight of this chart uses; they start over when all are taken. */
    public Map.Entry<String, String> nextColour() {
        for (Map.Entry<String, String> entry : NEON.entrySet()) {
            if (highlights.stream().noneMatch(highlight -> highlight.colour().equals(entry.getKey()))) return entry;
        }
        List<Map.Entry<String, String>> all = new ArrayList<>(NEON.entrySet());
        return all.get(counter % all.size());
    }

    /**
     * Sets a highlight. One for the same kinds and the same single pattern is replaced, so asking twice does
     * not stack two glows on each other.
     *
     * @param colour a name or web colour as {@link #colour} reads it; blank takes the next free one
     */
    public Highlight add(String label, Set<PatternKind> kinds, String only, String colour) {
        Map.Entry<String, String> chosen = colour == null || colour.isBlank() ? null : colour(colour).orElseThrow(() ->
                new IllegalArgumentException("Die Farbe „" + colour + "“ kenne ich nicht. Zur Wahl: " + String.join(", ", NEON.keySet())
                        + " oder eine Farbe als #rrggbb."));
        highlights.removeIf(highlight -> highlight.kinds().equals(kinds) && java.util.Objects.equals(highlight.only(), only));
        if (chosen == null) chosen = nextColour();
        Highlight highlight = new Highlight("h" + ++counter, label, chosen.getKey(), Color.web(chosen.getValue()),
                Set.copyOf(kinds), only, new LinkedHashSet<>(), System.nanoTime());
        highlights.add(highlight);
        return highlight;
    }

    public List<Highlight> highlights() {
        return List.copyOf(highlights);
    }

    public Optional<Highlight> byId(String id) {
        return highlights.stream().filter(highlight -> highlight.id().equalsIgnoreCase(id == null ? "" : id.strip())).findFirst();
    }

    public boolean remove(String id) {
        return highlights.removeIf(highlight -> highlight.id().equals(id));
    }

    /** Takes one pattern out of a highlight; the highlight goes with its last pattern. */
    public void exclude(String id, String pattern) {
        byId(id).ifPresent(highlight -> {
            highlight.excluded().add(pattern);
            if (matches(highlight).isEmpty()) highlights.remove(highlight);
        });
    }

    public boolean clear() {
        boolean any = !highlights.isEmpty();
        highlights.clear();
        return any;
    }

    /** Every kind some highlight asks for; what has to be looked for in the candles. */
    public Set<PatternKind> kinds() {
        Set<PatternKind> kinds = new LinkedHashSet<>();
        highlights.forEach(highlight -> kinds.addAll(highlight.kinds()));
        return kinds;
    }

    /** The patterns of the highlighted kinds found in the chart's candles. */
    public void setMatches(List<PatternMatch> values) {
        matches = values == null ? List.of() : List.copyOf(values);
    }

    /** The patterns that glow for a highlight right now. */
    public List<PatternMatch> matches(Highlight highlight) {
        return matches.stream().filter(highlight::covers).toList();
    }

    public void setDark(boolean value) {
        dark = value;
    }

    /** True while a highlight is still lighting up; the chart paints again until this is false. */
    public boolean lightingUp() {
        long now = System.nanoTime();
        return highlights.stream().anyMatch(highlight -> now - highlight.since() < LIGHT_UP);
    }

    /** The glowing pattern at a pixel of the last pass. */
    public Optional<Found> at(double x, double y) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (hit.contains(x, y)) return Optional.of(new Found(hit.highlight(), PatternLayer.id(hit.match())));
        }
        return Optional.empty();
    }

    /** How many patterns glowed in the last pass; for tests. */
    public int drawn() {
        return hits.size();
    }

    /** Where the first glowing pattern of the last pass can be clicked as {x, y}; null when none glows. For tests. */
    public double[] firstSpot() {
        if (hits.isEmpty()) return null;
        Hit hit = hits.get(0);
        if (!hit.pieces().isEmpty()) {
            double[] piece = hit.pieces().get(0);
            return new double[] {(piece[0] + piece[2]) / 2, (piece[1] + piece[3]) / 2};
        }
        return new double[] {(hit.left() + hit.right()) / 2, (hit.top() + hit.bottom()) / 2};
    }

    public void draw(GraphicsContext graphics, PatternLayer.View view, List<Candle> candles) {
        hits.clear();
        if (highlights.isEmpty() || matches.isEmpty() || view.count() <= 0 || candles.isEmpty()) return;
        graphics.save();
        graphics.beginPath();
        graphics.rect(view.left(), view.top(), view.right() - view.left(), view.bottom() - view.top());
        graphics.clip();
        graphics.setLineCap(StrokeLineCap.ROUND);
        graphics.setLineJoin(StrokeLineJoin.ROUND);
        graphics.setLineDashes((double[]) null);
        long now = System.nanoTime();
        int last = Math.min(candles.size(), view.first() + view.count()) - 1;
        for (Highlight highlight : highlights) {
            double strength = Math.min(1, (now - highlight.since()) / (double) LIGHT_UP);
            // On a light chart a neon colour is pale; it is drawn deeper and stronger there.
            Color colour = dark ? highlight.paint() : highlight.paint().deriveColor(0, 1.15, 0.78, 1);
            for (PatternMatch match : matches) {
                if (!highlight.covers(match)) continue;
                int to = Math.min(candles.size() - 1, Math.max(match.endIndex(), match.resolvedIndex()));
                if (to < view.first() || match.startIndex() > last) continue;
                List<double[]> pieces = match.kind().category() == PatternCategory.CANDLE ? List.of() : pieces(view, match);
                if (pieces.isEmpty()) box(graphics, view, match, candles, colour, strength, highlight);
                else lines(graphics, pieces, colour, strength, highlight, match);
            }
        }
        graphics.restore();
    }

    /** The shape of a formation: its price path, its borders and the line whose break confirms it. */
    private static List<double[]> pieces(PatternLayer.View view, PatternMatch match) {
        List<double[]> pieces = new ArrayList<>();
        boolean outline = false;
        for (PatternMatch.Line line : match.lines()) {
            outline |= line.role() == PatternMatch.LineRole.OUTLINE;
            if (line.role() == PatternMatch.LineRole.MIDDLE) continue;
            pieces.add(new double[] {view.x(line.fromIndex()), view.y().applyAsDouble(line.fromPrice()),
                    view.x(line.toIndex()), view.y().applyAsDouble(line.toPrice())});
        }
        if (!outline) {
            // Without a drawn price path the reference points say what the shape is: shoulder, head, shoulder.
            List<PatternMatch.Point> points = match.points();
            for (int i = 1; i < points.size(); i++) {
                pieces.add(new double[] {view.x(points.get(i - 1).index()), view.y().applyAsDouble(points.get(i - 1).price()),
                        view.x(points.get(i).index()), view.y().applyAsDouble(points.get(i).price())});
            }
        }
        return pieces;
    }

    private void lines(GraphicsContext graphics, List<double[]> pieces, Color colour, double strength, Highlight highlight, PatternMatch match) {
        double left = Double.POSITIVE_INFINITY, top = Double.POSITIVE_INFINITY, right = Double.NEGATIVE_INFINITY, bottom = Double.NEGATIVE_INFINITY;
        for (double[] piece : pieces) {
            left = Math.min(left, Math.min(piece[0], piece[2]));
            right = Math.max(right, Math.max(piece[0], piece[2]));
            top = Math.min(top, Math.min(piece[1], piece[3]));
            bottom = Math.max(bottom, Math.max(piece[1], piece[3]));
        }
        // From the wide, faint halo inwards to the bright core.
        double[][] passes = {{13, 0.07}, {8, 0.13}, {4.5, 0.24}, {1.8, 0.95}};
        for (double[] pass : passes) {
            graphics.setStroke(colour.deriveColor(0, 1, 1, pass[1] * strength));
            graphics.setLineWidth(pass[0]);
            for (double[] piece : pieces) graphics.strokeLine(piece[0], piece[1], piece[2], piece[3]);
        }
        hits.add(new Hit(highlight, match, left, top, right, bottom, pieces));
    }

    /** A candlestick pattern, or a formation without lines: a glowing frame around its candles. */
    private void box(GraphicsContext graphics, PatternLayer.View view, PatternMatch match, List<Candle> candles, Color colour,
                     double strength, Highlight highlight) {
        int from = Math.max(0, match.startIndex());
        int to = Math.min(candles.size() - 1, match.endIndex());
        if (to < from) return;
        double top = Double.POSITIVE_INFINITY;
        double bottom = Double.NEGATIVE_INFINITY;
        for (int i = from; i <= to; i++) {
            top = Math.min(top, view.y().applyAsDouble(candles.get(i).high().doubleValue()));
            bottom = Math.max(bottom, view.y().applyAsDouble(candles.get(i).low().doubleValue()));
        }
        double half = Math.max(3, view.step() / 2 + 2);
        double x = view.x(from) - half;
        double width = view.x(to) + half - x;
        double y = top - 5;
        double height = bottom + 5 - y;
        double round = Math.min(10, Math.min(width, height) / 2);
        graphics.setFill(colour.deriveColor(0, 1, 1, 0.10 * strength));
        graphics.fillRoundRect(x, y, width, height, round, round);
        double[][] passes = {{9, 0.08}, {5.5, 0.15}, {3, 0.26}, {1.3, 0.95}};
        for (double[] pass : passes) {
            graphics.setStroke(colour.deriveColor(0, 1, 1, pass[1] * strength));
            graphics.setLineWidth(pass[0]);
            graphics.strokeRoundRect(x, y, width, height, round, round);
        }
        hits.add(new Hit(highlight, match, x, y, x + width, y + height, List.of()));
    }

    private static double distance(double x, double y, double[] piece) {
        double dx = piece[2] - piece[0];
        double dy = piece[3] - piece[1];
        double length = dx * dx + dy * dy;
        double t = length == 0 ? 0 : Math.max(0, Math.min(1, ((x - piece[0]) * dx + (y - piece[1]) * dy) / length));
        return Math.hypot(x - (piece[0] + t * dx), y - (piece[1] + t * dy));
    }
}
