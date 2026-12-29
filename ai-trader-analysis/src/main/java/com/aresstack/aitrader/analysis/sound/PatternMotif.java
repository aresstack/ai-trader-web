package com.aresstack.aitrader.analysis.sound;

import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorPlacement;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.domain.Candle;

import java.util.List;
import java.util.Optional;

/**
 * What a recognised pattern sounds like. A chart formation gets a short motif that follows its shape: a top
 * goes up twice and breaks down, a flag runs, rests and runs on, a triangle narrows and breaks out. There is
 * one motif per family of formations, not one per formation, so that a handful of shapes is to be learnt.
 * A formation that took long sounds an octave lower, a short one an octave higher. A candlestick pattern is
 * no more than an accent of two notes, and only where it stands at a place that matters.
 *
 * <p>All of this is fixed rules; nothing is composed.
 */
public final class PatternMotif {
    /** The families of patterns that share a motif; what the user chooses a sound for. */
    public enum Family {
        TOP("Umkehr oben", "Doppeltop, Dreifachtop, Kopf-Schulter, umgekehrte Tasse"),
        BOTTOM("Umkehr unten", "Doppelboden, Dreifachboden, umgekehrte Kopf-Schulter, Tasse mit Henkel"),
        CONTINUATION("Fortsetzung", "Flaggen und Wimpel"),
        NARROWING("Verengung", "Dreieck, Keile, Rechteck"),
        WAVES("Wellen", "Elliott-Welle"),
        CANDLE("Kerzenmuster", "nur an einem Durchschnitt, einem Band, einem Pivot-Punkt oder der Linie einer Formation");

        private final String label;
        private final String members;

        Family(String label, String members) {
            this.label = label;
            this.members = members;
        }

        /** The name the user reads. */
        public String label() {
            return label;
        }

        /** Which patterns belong to it, in words. */
        public String members() {
            return members;
        }
    }

    /** A formation shorter than this many candles sounds an octave higher. */
    private static final int SHORT = 40;
    /** A formation longer than this many candles sounds an octave lower. */
    private static final int LONG = 150;
    /** How close, in shares of the usual candle range, a candle must come to a line to stand "at" it. */
    private static final double NEAR = 0.1;

    private PatternMotif() {
    }

    /** The family a pattern belongs to; empty for the trend channel, which is no event. */
    public static Optional<Family> family(PatternKind kind) {
        if (kind.category() == PatternCategory.CANDLE) return Optional.of(Family.CANDLE);
        return switch (kind) {
            case DOUBLE_TOP, TRIPLE_TOP, HEAD_AND_SHOULDERS, INVERTED_CUP_AND_HANDLE -> Optional.of(Family.TOP);
            case DOUBLE_BOTTOM, TRIPLE_BOTTOM, INVERTED_HEAD_AND_SHOULDERS, CUP_AND_HANDLE -> Optional.of(Family.BOTTOM);
            case BULLISH_FLAG, BEARISH_FLAG, BULLISH_PENNANT, BEARISH_PENNANT -> Optional.of(Family.CONTINUATION);
            case TRIANGLE, RECTANGLE, RISING_WEDGE, FALLING_WEDGE -> Optional.of(Family.NARROWING);
            case ELLIOTT_WAVE -> Optional.of(Family.WAVES);
            default -> Optional.empty();
        };
    }

    /**
     * The notes of a family's motif, one after the other.
     *
     * @param direction the way the pattern points; a top always points down and a bottom up
     * @param candles   how many candles the pattern spans, which sets the octave
     */
    public static int[] notes(Family family, PatternDirection direction, int candles) {
        boolean down = direction == PatternDirection.BEARISH;
        int[] notes = switch (family) {
            // Up to the top, back, up to the top again, and through the floor.
            case TOP -> new int[] {67, 74, 69, 74, 62};
            case BOTTOM -> new int[] {69, 62, 67, 62, 74};
            // The run, the rest against it, and on in the same direction.
            case CONTINUATION -> down ? new int[] {72, 65, 67, 69, 60} : new int[] {60, 67, 65, 64, 72};
            // Swings that become smaller, then the way out, if it has one.
            case NARROWING -> direction == PatternDirection.NEUTRAL ? new int[] {74, 62, 72, 64, 70, 66}
                    : down ? new int[] {74, 62, 72, 64, 70, 66, 59} : new int[] {74, 62, 72, 64, 70, 66, 77};
            // Five waves: three with the direction, two against it.
            case WAVES -> down ? new int[] {76, 69, 72, 64, 67, 60} : new int[] {60, 67, 64, 72, 69, 76};
            case CANDLE -> down ? new int[] {67, 60} : new int[] {72, 79};
        };
        int shift = family == Family.CANDLE ? 0 : candles < SHORT ? 12 : candles > LONG ? -12 : 0;
        if (shift != 0) for (int i = 0; i < notes.length; i++) notes[i] += shift;
        return notes;
    }

    /**
     * Whether a candle stands at a place that matters: its range touches a moving average, a band or a pivot
     * level drawn over the price, or a border or trigger line of a formation that is still of interest.
     *
     * @param index      the candle, as an index into the candles
     * @param overlays   the computed indicators of the chart; those in their own area are not looked at
     * @param formations the recognised patterns of the chart
     */
    public static boolean atLevel(List<Candle> candles, int index, List<IndicatorResult> overlays, List<PatternMatch> formations) {
        if (index < 0 || index >= candles.size()) return false;
        Candle candle = candles.get(index);
        if (candle.high() == null || candle.low() == null) return false;
        double margin = NEAR * MarketTonality.usualRange(candles, index);
        double low = candle.low().doubleValue() - margin;
        double high = candle.high().doubleValue() + margin;
        for (IndicatorResult result : overlays) {
            if (result.placement() != IndicatorPlacement.OVERLAY) continue;
            switch (result.spec().type()) {
                case SMA, EMA, WMA, BOLLINGER, ENVELOPES, PIVOT_POINTS -> {
                    for (IndicatorLine line : result.lines()) {
                        double value = line.at(index);
                        if (value >= low && value <= high) return true;
                    }
                }
                default -> {
                    // A stop line or a highest price is not a place a candle "stands at".
                }
            }
        }
        for (PatternMatch match : formations) {
            if (match.kind().category() != PatternCategory.CHART || !match.alive()) continue;
            for (PatternMatch.Line line : match.lines()) {
                if (line.role() != PatternMatch.LineRole.BOUNDARY && line.role() != PatternMatch.LineRole.TRIGGER) continue;
                if (index < line.fromIndex()) continue;
                double value = line.at(index);
                if (value >= low && value <= high) return true;
            }
        }
        return false;
    }
}
