package com.aresstack.aitrader.analysis.pattern;

import java.util.List;
import java.util.OptionalInt;

/**
 * How cleanly a chart formation is shaped, from 0 to 100.
 *
 * <p>The value compares the formation's own reference points with the textbook shape: tops at
 * the same level, legs of the same length, borders that clearly run together, a shallow pause
 * after a pole, a centred cup. It is computed from the points and lines of the match alone, so
 * it is as causal as the match itself. It says nothing about how often such a formation is
 * followed by the expected move; that would have to be measured on past data.
 *
 * <p>Candlestick patterns and the trend channel have no such value.
 */
public final class PatternQuality {
    private PatternQuality() {
    }

    public static OptionalInt score(PatternMatch match) {
        double value = switch (match.kind()) {
            case DOUBLE_TOP -> doubleTop(match, 1);
            case DOUBLE_BOTTOM -> doubleTop(match, -1);
            case TRIPLE_TOP -> tripleTop(match, 1);
            case TRIPLE_BOTTOM -> tripleTop(match, -1);
            case HEAD_AND_SHOULDERS -> headAndShoulders(match, 1);
            case INVERTED_HEAD_AND_SHOULDERS -> headAndShoulders(match, -1);
            case ELLIOTT_WAVE -> elliott(match);
            case RECTANGLE -> rectangle(match);
            case TRIANGLE, RISING_WEDGE, FALLING_WEDGE -> converging(match);
            case BULLISH_FLAG, BULLISH_PENNANT -> flag(match, 1);
            case BEARISH_FLAG, BEARISH_PENNANT -> flag(match, -1);
            case CUP_AND_HANDLE -> cup(match, 1);
            case INVERTED_CUP_AND_HANDLE -> cup(match, -1);
            default -> Double.NaN;
        };
        if (Double.isNaN(value)) return OptionalInt.empty();
        return OptionalInt.of((int) Math.round(100 * Math.max(0, Math.min(1, value))));
    }

    /** 1 when there is no difference, 0 at the limit and beyond. */
    private static double closeness(double difference, double limit) {
        if (!(limit > 0)) return 0;
        return Math.max(0, Math.min(1, 1 - Math.abs(difference) / limit));
    }

    /** 1 when both are the same size, towards 0 the more lopsided they are. */
    private static double balance(double a, double b) {
        double larger = Math.max(Math.abs(a), Math.abs(b));
        return larger > 0 ? Math.min(Math.abs(a), Math.abs(b)) / larger : 0;
    }

    private static double doubleTop(PatternMatch match, int sign) {
        List<PatternMatch.Point> p = match.points();
        if (p.size() < 3) return Double.NaN;
        double top1 = sign * p.get(0).price(), neck = sign * p.get(1).price(), top2 = sign * p.get(2).price();
        double height = Math.min(top1, top2) - neck;
        double level = closeness(top1 - top2, 0.2 * height);
        double time = balance(p.get(1).index() - p.get(0).index(), p.get(2).index() - p.get(1).index());
        return 0.6 * level + 0.4 * time;
    }

    private static double tripleTop(PatternMatch match, int sign) {
        List<PatternMatch.Point> p = match.points();
        if (p.size() < 5) return Double.NaN;
        double t1 = sign * p.get(0).price(), n1 = sign * p.get(1).price(), t2 = sign * p.get(2).price(),
                n2 = sign * p.get(3).price(), t3 = sign * p.get(4).price();
        double lowest = Math.min(t1, Math.min(t2, t3));
        double height = lowest - Math.min(n1, n2);
        double level = closeness(Math.max(t1, Math.max(t2, t3)) - lowest, 0.2 * height);
        double neck = closeness(n1 - n2, 0.5 * height);
        double time = balance(p.get(2).index() - p.get(0).index(), p.get(4).index() - p.get(2).index());
        return 0.45 * level + 0.2 * neck + 0.35 * time;
    }

    private static double headAndShoulders(PatternMatch match, int sign) {
        List<PatternMatch.Point> p = match.points();
        if (p.size() < 5) return Double.NaN;
        double left = sign * p.get(0).price(), n1 = sign * p.get(1).price(), head = sign * p.get(2).price(),
                n2 = sign * p.get(3).price(), right = sign * p.get(4).price();
        double height = head - (n1 + n2) / 2;
        double shoulders = closeness(left - right, 0.4 * height);
        double neck = closeness(n1 - n2, 0.5 * height);
        double time = balance(p.get(2).index() - p.get(0).index(), p.get(4).index() - p.get(2).index());
        double prominence = height > 0 ? Math.min(1, (head - Math.max(left, right)) / (0.4 * height)) : 0;
        return 0.3 * shoulders + 0.25 * neck + 0.25 * time + 0.2 * prominence;
    }

    /** The usual proportions of an impulse: wave 3 the longest, wave 2 gives back about half, wave 4 about a third. */
    private static double elliott(PatternMatch match) {
        List<PatternMatch.Point> p = match.points();
        if (p.size() < 6) return Double.NaN;
        double w1 = Math.abs(p.get(1).price() - p.get(0).price());
        double w2 = Math.abs(p.get(2).price() - p.get(1).price());
        double w3 = Math.abs(p.get(3).price() - p.get(2).price());
        double w4 = Math.abs(p.get(4).price() - p.get(3).price());
        double w5 = Math.abs(p.get(5).price() - p.get(4).price());
        if (!(w1 > 0) || !(w3 > 0)) return Double.NaN;
        double longest = w3 >= w1 && w3 >= w5 ? 1 : 0.4;
        double second = within(w2 / w1, 0.382, 0.786, 0.25);
        double fourth = within(w4 / w3, 0.236, 0.5, 0.25);
        return 0.4 * longest + 0.3 * second + 0.3 * fourth;
    }

    /** 1 inside the range, falling to 0 over {@code fade} outside of it. */
    private static double within(double value, double from, double to, double fade) {
        if (value >= from && value <= to) return 1;
        return closeness(value < from ? from - value : value - to, fade);
    }

    /**
     * The outer two highs and the outer two lows of a formation between two borders, as {highs, lows}; null
     * when the points do not fit.
     */
    private static double[][] borders(PatternMatch match) {
        List<PatternMatch.Point> p = match.points();
        int last = p.size() - 1;
        if (p.size() < 4 || match.lines().size() < 2) return null;
        boolean highFirst = p.get(0).price() > p.get(1).price();
        // Highs and lows take turns, so every second point from either end is of the same kind.
        boolean highLast = highFirst == (last % 2 == 0);
        PatternMatch.Point h0 = p.get(highFirst ? 0 : 1), h1 = p.get(highLast ? last : last - 1);
        PatternMatch.Point l0 = p.get(highFirst ? 1 : 0), l1 = p.get(highLast ? last - 1 : last);
        return new double[][] {{h0.index(), h0.price(), h1.index(), h1.price()}, {l0.index(), l0.price(), l1.index(), l1.price()}};
    }

    private static double rectangle(PatternMatch match) {
        double[][] b = borders(match);
        if (b == null) return Double.NaN;
        double height = (b[0][1] + b[0][3]) / 2 - (b[1][1] + b[1][3]) / 2;
        double flat = (closeness(b[0][1] - b[0][3], 0.2 * height) + closeness(b[1][1] - b[1][3], 0.2 * height)) / 2;
        double spread = balance(b[0][2] - b[0][0], b[1][2] - b[1][0]);
        return 0.7 * flat + 0.3 * spread;
    }

    private static double converging(PatternMatch match) {
        double[][] b = borders(match);
        if (b == null) return Double.NaN;
        PatternMatch.Line upper = match.lines().get(0), lower = match.lines().get(1);
        double gapStart = upper.at(match.startIndex()) - lower.at(match.startIndex());
        double gapEnd = upper.at(match.endIndex()) - lower.at(match.endIndex());
        if (!(gapStart > 0)) return Double.NaN;
        // Borders that close to a third of the opening or less run together clearly; at three quarters barely.
        double closing = closeness(Math.max(0, gapEnd / gapStart - 0.3), 0.45);
        double spread = balance(b[0][2] - b[0][0], b[1][2] - b[1][0]);
        return 0.6 * closing + 0.4 * spread;
    }

    private static double flag(PatternMatch match, int sign) {
        List<PatternMatch.Point> p = match.points();
        if (p.size() < 5 || match.lines().size() < 3) return Double.NaN;
        double base = sign * p.get(0).price(), tip = sign * p.get(1).price();
        double pole = tip - base;
        if (!(pole > 0)) return Double.NaN;
        double deepest = Math.min(sign * p.get(2).price(), sign * p.get(4).price());
        double shallow = closeness(Math.max(0, tip - deepest), 0.5 * pole);
        PatternMatch.Line upper = match.lines().get(1), lower = match.lines().get(2);
        int from = p.get(1).index(), to = p.get(4).index();
        double gapStart = Math.abs(upper.at(from) - lower.at(from));
        double gapEnd = Math.abs(upper.at(to) - lower.at(to));
        boolean pennant = match.kind() == PatternKind.BULLISH_PENNANT || match.kind() == PatternKind.BEARISH_PENNANT;
        double tidy = !(gapStart > 0) ? 0 : pennant ? closeness(gapEnd / gapStart, 0.6) : closeness(gapEnd / gapStart - 1, 0.5);
        int poleBars = Math.max(1, p.get(1).index() - p.get(0).index());
        double brief = Math.min(1, 2.0 * poleBars / Math.max(1, to - from));
        return 0.45 * shallow + 0.35 * tidy + 0.2 * brief;
    }

    private static double cup(PatternMatch match, int sign) {
        List<PatternMatch.Point> p = match.points();
        if (p.size() < 4) return Double.NaN;
        PatternMatch.Point left = p.get(0), rim = p.get(p.size() - 2), handle = p.get(p.size() - 1);
        PatternMatch.Point bottom = p.get(1);
        for (int k = 1; k < p.size() - 2; k++) {
            if (sign * p.get(k).price() < sign * bottom.price()) bottom = p.get(k);
        }
        double depth = sign * rim.price() - sign * bottom.price();
        int width = rim.index() - left.index();
        if (!(depth > 0) || width <= 0) return Double.NaN;
        double rims = closeness(left.price() - rim.price(), 0.3 * depth);
        double centred = closeness((bottom.index() - left.index()) / (double) width - 0.5, 0.25);
        double shallow = closeness(sign * rim.price() - sign * handle.price(), 0.5 * depth);
        return 0.4 * rims + 0.35 * centred + 0.25 * shallow;
    }
}
