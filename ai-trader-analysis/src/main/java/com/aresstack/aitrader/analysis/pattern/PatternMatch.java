package com.aresstack.aitrader.analysis.pattern;

import java.util.List;

/**
 * One recognised pattern. All indices are candle indices of the series the detection ran on.
 *
 * <p>Nothing about a match was known before the close of {@link #knownIndex()}: a backtest may
 * act on it from the next candle at the earliest. A candlestick pattern is complete with its
 * last candle. A formation is first {@link Status#FORMING}; a later close beyond its trigger
 * line confirms it at {@link #resolvedIndex()}, a close beyond the opposite level or the end of
 * the follow-up window ends it. The status is the one at the end of the series; what it was at
 * an earlier candle follows from {@code resolvedIndex}.
 *
 * <p>No probability is given: the rules say whether a shape is there, not how it will end.
 *
 * @param direction     traditional reading of the shape, a description and no forecast
 * @param startIndex    first candle of the shape
 * @param endIndex      last candle of the shape itself (for a formation its last reference point)
 * @param knownIndex    candle whose close made the shape known
 * @param resolvedIndex candle that confirmed or ended the formation; -1 while forming
 * @param points        reference points in time order (swing points, rims, wave ends)
 * @param lines         boundary, neckline and trend lines through the reference points
 * @param note          the variant or the chosen definition in a few words; may be empty
 */
public record PatternMatch(PatternKind kind, PatternDirection direction, int startIndex, int endIndex, int knownIndex,
                           Status status, int resolvedIndex, List<Point> points, List<Line> lines, String note) {

    public enum Status {
        /** Shape complete, trigger line not yet crossed. */
        FORMING("offen"),
        /** A candle closed beyond the trigger line. */
        CONFIRMED("bestätigt"),
        /** A candle closed beyond the opposite level: the shape did not hold. */
        FAILED("gescheitert"),
        /** Neither happened within the follow-up window. */
        EXPIRED("abgelaufen");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** A reference point of the shape; the label is short ("Kopf", "1", "Boden") or empty. */
    public record Point(int index, double price, String label) {
    }

    public enum LineRole {
        /** Upper or lower border of the shape. */
        BOUNDARY,
        /** The line whose break confirms the shape. */
        TRIGGER,
        /** The price path of the shape itself, point to point. */
        OUTLINE,
        /** Middle line of a trend channel. */
        MIDDLE
    }

    public record Line(int fromIndex, double fromPrice, int toIndex, double toPrice, LineRole role) {
        /** The line's price at a candle, also beyond its end points. */
        public double at(int index) {
            if (toIndex == fromIndex) return toPrice;
            return fromPrice + (toPrice - fromPrice) * (index - fromIndex) / (double) (toIndex - fromIndex);
        }

        public double slope() {
            return toIndex == fromIndex ? 0 : (toPrice - fromPrice) / (toIndex - fromIndex);
        }
    }

    public PatternMatch {
        points = points == null ? List.of() : List.copyOf(points);
        lines = lines == null ? List.of() : List.copyOf(lines);
        note = note == null ? "" : note;
    }

    /** A candlestick pattern: complete and known with its last candle. */
    public static PatternMatch candles(PatternKind kind, int startIndex, int endIndex) {
        return new PatternMatch(kind, kind.direction(), startIndex, endIndex, endIndex, Status.CONFIRMED, endIndex,
                List.of(), List.of(), "");
    }

    public boolean confirmed() {
        return status == Status.CONFIRMED;
    }

    /** True while the shape is still of interest: forming or confirmed. */
    public boolean alive() {
        return status == Status.FORMING || status == Status.CONFIRMED;
    }

    /** The status as it was known at the close of a candle; empty before the match was known. */
    public java.util.Optional<Status> statusAt(int index) {
        if (index < knownIndex) return java.util.Optional.empty();
        if (resolvedIndex >= 0 && index >= resolvedIndex) return java.util.Optional.of(status);
        return java.util.Optional.of(kind.category() == PatternCategory.CANDLE ? Status.CONFIRMED : Status.FORMING);
    }

    PatternMatch resolved(Status newStatus, int index) {
        return new PatternMatch(kind, direction, startIndex, endIndex, knownIndex, newStatus, index, points, lines, note);
    }

    PatternMatch as(PatternDirection newDirection) {
        return new PatternMatch(kind, newDirection, startIndex, endIndex, knownIndex, status, resolvedIndex, points, lines, note);
    }
}
