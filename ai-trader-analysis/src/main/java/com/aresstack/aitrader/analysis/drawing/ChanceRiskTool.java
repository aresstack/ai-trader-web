package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.analysis.drawing.DrawingShape.Role;
import com.aresstack.aitrader.application.trading.plan.PlanMarks;
import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * "Chance und Risiko": where one buys, gives up and takes the gain, as one box with a zone up to the target and one
 * down to the stop. Only for rising prices.
 *
 * <p>One press makes it. Pressed at the entry and dragged down, the mouse ends at the stop, dragged up at the target;
 * the other one follows at the usual distance. A click alone takes both from the candles on screen, by the rules a
 * trade plan proposes its prices with ({@link PlanMarks}). Afterwards each of the three prices and both ends move on
 * their own.
 *
 * <p>The box is as wide as the trade is to last. Anchors: the entry at its left end, then stop and target at its right end.
 */
public final class ChanceRiskTool implements DrawingTool {
    public static final String ID = "chance-risk";
    public static final String LABEL = "Chance und Risiko";

    /** Places of the three prices among the anchors. */
    public static final int ENTRY = 0, STOP = 1, TARGET = 2;

    /** Without a better reason one wants to win so many times what one may lose, as in a trade plan. */
    private static final double USUAL = 2.5;
    /** Worth taking at all; a target at the edge of the picture has to reach this. */
    private static final double WORTH = 2;
    /** Width of a box whose width was not drawn: a part of the picture, but never less nor more than so many pixels. */
    private static final double PART = 0.26, NARROWEST = 60, WIDEST = 220;
    private static final double MARGIN = 6;
    /** A movement of the mouse below this is a click, sideways one below that draws no width. */
    private static final double CLICK = 4, DRAWN = 24;
    /** Pixels that always stay between two prices and between both ends of the box. */
    private static final double APART = 3, SLIM = 12;
    /** Pixels between entry and stop of a new box. */
    private static final double CLEAR = 14;
    /** The candles on screen are read as so many steps, so that a day of minutes and years of days give equal boxes. */
    private static final int STEPS = 60, FEWEST = 16;
    private static final double GRAB = 4;

    /** The three prices of a drawing. */
    public record Levels(double entry, double stop, double target) {
        /** What may be won for every unit that may be lost. */
        public double chancePerRisk() {
            return (target - entry) / (entry - stop);
        }

        private boolean rising() {
            return stop > 0 && stop < entry && entry < target;
        }
    }

    /** From when to when the trade is to last. */
    public record Span(java.time.Instant from, java.time.Instant to) {
    }

    /** How long a trade is to last: from the left to the right end of the box. */
    public static Span span(Drawing drawing) {
        return new Span(drawing.anchor(ENTRY).time(), drawing.anchor(STOP).time());
    }

    /** Entry, stop and target; empty for another drawing and for one that makes no sense. */
    public static Optional<Levels> levels(Drawing drawing) {
        if (!ID.equals(drawing.tool()) || drawing.anchors().size() != 3) return Optional.empty();
        return Optional.of(new Levels(drawing.anchor(ENTRY).price(), drawing.anchor(STOP).price(), drawing.anchor(TARGET).price())).filter(Levels::rising);
    }

    @Override public String id() { return ID; }

    @Override public String label() { return LABEL; }

    @Override public String group() { return "Handel"; }

    @Override public String icon() { return "M4 4 H20 V13 H4 Z M4 13 V20 H20 V13 M12 10.5 V6.5 M10 8.3 L12 6.3 L14 8.3"; }

    @Override public int anchorCount() { return 3; }

    @Override public boolean oneGesture() { return true; }

    @Override public String points() { return "Einstieg, Stopp und Ziel in beliebiger Reihenfolge, vom ersten bis zum letzten Zeitpunkt die Haltedauer"; }

    @Override public boolean styled() { return false; }

    // ── What is seen ───────────────────────────────────────────

    /** Where the box lies in the picture. */
    public record Box(double left, double right, double entry, double stop, double target) {
        public double middle() {
            return (left + right) / 2;
        }
    }

    /** The drawing with all its three prices, also while the mouse still draws it. */
    public static Drawing whole(Drawing drawing, ChartProjection projection) {
        return drawing.anchors().size() < 3 ? complete(drawing, projection) : drawing;
    }

    /** The box of a drawing, also while the mouse still draws it; empty when it has none. */
    public static Optional<Box> box(Drawing drawing, ChartProjection projection) {
        Drawing whole = whole(drawing, projection);
        return levels(whole).map(levels -> {
            double left = projection.x(whole.anchor(ENTRY)), right = projection.x(whole.anchor(STOP));
            return new Box(left, Math.max(right, left + SLIM), projection.y(levels.entry()), projection.y(levels.stop()), projection.y(levels.target()));
        });
    }

    @Override public List<DrawingShape> shapes(Drawing drawing, ChartProjection projection) {
        return box(drawing, projection).<List<DrawingShape>>map(box -> List.of(
                new DrawingShape.Zone(box.left(), box.target(), box.right() - box.left(), box.entry() - box.target(), Role.TARGET),
                new DrawingShape.Zone(box.left(), box.entry(), box.right() - box.left(), box.stop() - box.entry(), Role.STOP),
                new DrawingShape.Level(box.left(), box.right(), box.target(), Role.TARGET),
                new DrawingShape.Level(box.left(), box.right(), box.stop(), Role.STOP),
                new DrawingShape.Level(box.left(), box.right(), box.entry(), Role.ENTRY))).orElse(List.of());
    }

    @Override public List<DrawingShape.Point> handles(Drawing drawing, ChartProjection projection) {
        return box(drawing, projection).map(box -> List.of(new DrawingShape.Point(box.left(), box.entry()),
                new DrawingShape.Point(box.right(), box.stop()), new DrawingShape.Point(box.right(), box.target()))).orElse(List.of());
    }

    /** The three prices come before both ends, since they are what one mostly wants to change. */
    @Override public Edge edge(Drawing drawing, double x, double y, ChartProjection projection) {
        Box box = box(drawing, projection).orElse(null);
        if (box == null || x < box.left() - GRAB || x > box.right() + GRAB || y < box.target() - GRAB || y > box.stop() + GRAB) return null;
        double[] edges = {box.entry(), box.stop(), box.target()};
        int nearest = -1;
        for (int i = 0; i < edges.length; i++) {
            double distance = Math.abs(edges[i] - y);
            if (distance <= GRAB && (nearest < 0 || distance < Math.abs(edges[nearest] - y))) nearest = i;
        }
        if (nearest >= 0) return new Edge(nearest, false);
        return x >= box.right() - GRAB ? new Edge(STOP, true) : x <= box.left() + GRAB ? new Edge(ENTRY, true) : null;
    }

    // ── Changing it ────────────────────────────────────────────

    @Override public Drawing move(Drawing drawing, double dx, double dy, ChartProjection projection) {
        List<ChartPoint> anchors = new ArrayList<>();
        double entry = drawing.anchor(ENTRY).price();
        // The box keeps its shape: all three go by the same amount, which brings the entry to a round price.
        double by = dy == 0 ? 0 : projection.rounded(projection.price(projection.y(entry) + dy)) - entry;
        double lowest = drawing.anchors().stream().mapToDouble(ChartPoint::price).min().orElse(entry);
        if (lowest + by <= 0) by = 0;
        for (ChartPoint anchor : drawing.anchors()) {
            java.time.Instant time = dx == 0 ? anchor.time() : projection.time(projection.index(anchor.time()) + projection.indexOfX(dx) - projection.indexOfX(0));
            anchors.add(new ChartPoint(time, tidy(anchor.price() + by)));
        }
        return drawing.withAnchors(anchors);
    }

    /** Stop below, target above the entry, whatever the mouse does; both share the right end of the box. */
    @Override public Drawing moveAnchor(Drawing drawing, int anchor, double x, double y, ChartProjection projection) {
        Levels levels = levels(drawing).orElse(null);
        if (levels == null || anchor < ENTRY || anchor > TARGET) return drawing;
        double apart = APART * perPixel(projection);
        ChartPoint moved = drawing.anchor(anchor);
        // A handle that only goes sideways leaves the price alone, however coarse the picture is.
        double price = Math.abs(projection.y(moved) - y) < 0.5 ? moved.price() : projection.price(y);
        double wanted = switch (anchor) {
            case ENTRY -> Math.max(levels.stop() + apart, Math.min(levels.target() - apart, price));
            case STOP -> Math.max(apart, Math.min(levels.entry() - apart, price));
            default -> Math.max(levels.entry() + apart, price);
        };
        if (wanted != moved.price()) wanted = projection.rounded(wanted);
        List<ChartPoint> anchors = new ArrayList<>(drawing.anchors());
        anchors.set(anchor, new ChartPoint(moved.time(), wanted));
        Drawing priced = drawing.withAnchors(anchors);
        // Only where the picture is too coarse for three prices.
        if (levels(priced).isEmpty()) priced = drawing;
        double before = projection.x(moved);
        if (Math.abs(before - x) < 0.5) return priced;
        if (anchor == ENTRY) {
            double left = Math.min(x, projection.x(drawing.anchor(STOP)) - SLIM);
            return priced.withAnchor(ENTRY, priced.anchor(ENTRY).withTime(projection.time(projection.indexOfX(left))));
        }
        java.time.Instant end = projection.time(projection.indexOfX(Math.max(x, projection.x(drawing.anchor(ENTRY)) + SLIM)));
        return priced.withAnchor(STOP, priced.anchor(STOP).withTime(end)).withAnchor(TARGET, priced.anchor(TARGET).withTime(end));
    }

    // ── Making it ──────────────────────────────────────────────

    /** @throws IllegalArgumentException when three prices are given that are not three different ones */
    @Override public Drawing finish(Drawing drawing, ChartProjection projection) {
        return drawing.anchors().size() < 3 ? whole(drawing, projection) : ordered(drawing, projection);
    }

    /** Three points in any order: the lowest is the stop, the highest the target. */
    private static Drawing ordered(Drawing drawing, ChartProjection projection) {
        List<ChartPoint> byPrice = drawing.anchors().stream().sorted(java.util.Comparator.comparingDouble(ChartPoint::price)).toList();
        Levels levels = new Levels(byPrice.get(1).price(), byPrice.get(0).price(), byPrice.get(2).price());
        if (!levels.rising()) throw new IllegalArgumentException("Einstieg, Stopp und Ziel müssen drei verschiedene Kurse sein.");
        double from = drawing.anchors().stream().mapToDouble(projection::x).min().orElseThrow();
        double to = drawing.anchors().stream().mapToDouble(projection::x).max().orElseThrow();
        return drawing.withAnchors(anchors(to - from < SLIM ? span(from, from, projection) : new double[] {from, to}, levels, projection));
    }

    /** The whole drawing out of what the mouse has said so far: the entry, and perhaps one of the other two. */
    private static Drawing complete(Drawing drawing, ChartProjection projection) {
        ChartPoint from = drawing.anchor(0), to = drawing.anchors().size() > 1 ? drawing.anchor(1) : from;
        double entry = projection.rounded(from.price()), least = CLEAR * perPixel(projection), down = projection.y(to) - projection.y(from);
        double[] span = span(projection.x(from), projection.x(to), projection);
        double stop, target;
        if (down >= CLICK) {
            stop = to.price();
            target = entry + USUAL * (entry - stop);
        } else if (down <= -CLICK) {
            target = to.price();
            stop = entry - (target - entry) / USUAL;
        } else {
            PlanMarks marks = marks(projection, projection.x(from), projection.indexOfX(span[1]) - projection.indexOfX(span[0]));
            stop = marks == null ? entry - 0.1 * (projection.price(projection.top()) - projection.price(projection.bottom())) : marks.stop(price(entry)).price().doubleValue();
            stop = Math.min(stop, entry - least);
            // Whatever the candles say, a new box shows both its ends where there is room for them.
            double floor = projection.price(projection.bottom() - MARGIN);
            if (stop < floor && entry - floor >= least) stop = floor;
            stop = projection.rounded(Math.max(stop, entry * 0.02));
            target = marks == null || stop >= entry ? entry + USUAL * (entry - stop) : marks.target(price(entry), price(stop)).price().doubleValue();
            double ceiling = projection.price(projection.top() + MARGIN);
            if (target > ceiling && ceiling - entry >= WORTH * (entry - stop)) target = ceiling;
        }
        stop = projection.rounded(Math.max(stop, entry * 0.02));
        target = projection.rounded(target);
        // Two prices that round to the same one keep the least distance the picture shows.
        double step = APART * perPixel(projection);
        if (stop >= entry) stop = projection.rounded(entry - step);
        if (target <= entry) target = projection.rounded(entry + step);
        return drawing.withAnchors(anchors(span, new Levels(entry, stop, target), projection));
    }

    private static List<ChartPoint> anchors(double[] span, Levels levels, ChartProjection projection) {
        java.time.Instant start = projection.time(projection.indexOfX(span[0])), end = projection.time(projection.indexOfX(span[1]));
        return List.of(new ChartPoint(start, levels.entry()), new ChartPoint(end, levels.stop()), new ChartPoint(end, levels.target()));
    }

    /** Left and right end: as drawn, or of the usual width from the entry on, within the picture. */
    private static double[] span(double from, double to, ChartProjection projection) {
        if (Math.abs(to - from) >= DRAWN) return new double[] {Math.min(from, to), Math.max(from, to)};
        double width = Math.max(NARROWEST, Math.min(WIDEST, (projection.right() - projection.left()) * PART));
        double right = Math.min(from + width, projection.right() - MARGIN);
        return new double[] {Math.max(projection.left(), right - width), right};
    }

    /**
     * The candles on screen up to a place, read like the days a trade plan looks at; null when they are too few.
     *
     * @param width candles the box is wide: so long the trade is to last
     */
    private static PlanMarks marks(ChartProjection projection, double x, double width) {
        int first = Math.max(0, (int) Math.ceil(projection.indexOfX(projection.left())));
        int last = Math.min(projection.candleCount() - 1, (int) Math.floor(projection.indexOfX(x) + 0.5));
        int count = last - first + 1;
        if (count < FEWEST) return null;
        int each = Math.max(1, (int) Math.round(count / (double) STEPS));
        List<Candle> steps = new ArrayList<>();
        // Counted from the end, so that the latest step is a whole one.
        for (int end = last; end - each + 1 >= first; end -= each) steps.add(0, together(projection, end - each + 1, end));
        return steps.size() < FEWEST ? null : PlanMarks.of(steps, ZoneOffset.UTC, (int) Math.round(width / each));
    }

    private static Candle together(ChartProjection projection, int from, int to) {
        Candle start = projection.candle(from), end = projection.candle(to);
        BigDecimal high = start.high(), low = start.low();
        for (int i = from + 1; i <= to; i++) {
            high = high.max(projection.candle(i).high());
            low = low.min(projection.candle(i).low());
        }
        return new Candle(start.time(), start.open(), high, low, end.close(), start.volume());
    }

    private static double perPixel(ChartProjection projection) {
        return (projection.price(projection.top()) - projection.price(projection.bottom())) / Math.max(1, projection.bottom() - projection.top());
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value);
    }

    /** Without the crumbs of adding two decimal numbers. */
    private static double tidy(double value) {
        return Math.round(value * 1e6) / 1e6;
    }
}
