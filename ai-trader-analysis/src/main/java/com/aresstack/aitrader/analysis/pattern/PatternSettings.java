package com.aresstack.aitrader.analysis.pattern;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * A value for every tolerance of the recognition, unchangeable. What each one means, its limits and the
 * ready sets are in {@link PatternTolerance}; which one the application uses is in {@link PatternRules}.
 */
public final class PatternSettings {
    private static final PatternTolerance[] TOLERANCES = PatternTolerance.values();
    private static final PatternSettings[] READY = new PatternSettings[PatternStrictness.values().length];

    static {
        for (PatternStrictness strictness : PatternStrictness.values()) {
            double[] values = new double[TOLERANCES.length];
            for (PatternTolerance tolerance : TOLERANCES) values[tolerance.ordinal()] = tolerance.value(strictness);
            READY[strictness.ordinal()] = new PatternSettings(values);
        }
    }

    private final double[] values;

    private PatternSettings(double[] values) {
        this.values = values;
    }

    /** The normal strictness. */
    public static PatternSettings defaults() {
        return of(PatternStrictness.NORMAL);
    }

    public static PatternSettings of(PatternStrictness strictness) {
        return READY[strictness.ordinal()];
    }

    public double value(PatternTolerance tolerance) {
        return values[tolerance.ordinal()];
    }

    /** The same with another value for one tolerance, moved into its limits. */
    public PatternSettings with(PatternTolerance tolerance, double value) {
        double[] changed = values.clone();
        changed[tolerance.ordinal()] = tolerance.limit(value);
        return new PatternSettings(changed);
    }

    /** The ready set these values are, if they are one. */
    public Optional<PatternStrictness> strictness() {
        for (PatternStrictness strictness : PatternStrictness.values()) if (equals(of(strictness))) return Optional.of(strictness);
        return Optional.empty();
    }

    /** The ready set with the fewest differences; the normal one when several are equally close. */
    public PatternStrictness nearest() {
        PatternStrictness nearest = PatternStrictness.NORMAL;
        for (PatternStrictness strictness : PatternStrictness.values()) {
            if (differences(strictness).size() < differences(nearest).size()) nearest = strictness;
        }
        return nearest;
    }

    /** What differs from a ready set. */
    public Map<PatternTolerance, Double> differences(PatternStrictness from) {
        Map<PatternTolerance, Double> found = new EnumMap<>(PatternTolerance.class);
        for (PatternTolerance tolerance : TOLERANCES) if (value(tolerance) != tolerance.value(from)) found.put(tolerance, value(tolerance));
        return found;
    }

    @Override public boolean equals(Object other) {
        return other instanceof PatternSettings that && Arrays.equals(values, that.values);
    }

    @Override public int hashCode() {
        return Arrays.hashCode(values);
    }

    @Override public String toString() {
        return strictness().map(PatternStrictness::label).orElseGet(() -> nearest().label() + " mit " + differences(nearest()));
    }

    // ── The names the rules read by ─────────────────────────────

    private int whole(PatternTolerance tolerance) {
        return (int) Math.round(value(tolerance));
    }

    int averagePeriod() {
        return whole(PatternTolerance.AVERAGE_PERIOD);
    }

    double longBody() {
        return value(PatternTolerance.LONG_BODY);
    }

    double shortBody() {
        return value(PatternTolerance.SHORT_BODY);
    }

    double dojiBody() {
        return value(PatternTolerance.DOJI_BODY);
    }

    double shortShadow() {
        return value(PatternTolerance.SHORT_SHADOW);
    }

    double longShadowShare() {
        return value(PatternTolerance.LONG_SHADOW);
    }

    double equalRange() {
        return value(PatternTolerance.EQUAL_PRICE);
    }

    int trendPeriod() {
        return whole(PatternTolerance.TREND_PERIOD);
    }

    double trendMove() {
        return value(PatternTolerance.TREND_MOVE);
    }

    double leastRange() {
        return value(PatternTolerance.LEAST_RANGE);
    }

    double edge() {
        return value(PatternTolerance.EDGE);
    }

    boolean quietShapesAtEdgeOnly() {
        return value(PatternTolerance.QUIET_SHAPES) > 0;
    }

    double leastGap() {
        return value(PatternTolerance.LEAST_GAP);
    }

    double engulfingBody() {
        return value(PatternTolerance.ENGULFING_BODY);
    }

    double tradedShare() {
        return value(PatternTolerance.TRADED_SHARE);
    }

    int priceSteps() {
        return whole(PatternTolerance.PRICE_STEPS);
    }

    int swingStrength() {
        return whole(PatternTolerance.SWING_STRENGTH);
    }

    int atrPeriod() {
        return whole(PatternTolerance.ATR_PERIOD);
    }

    double minHeightAtr() {
        return value(PatternTolerance.LEAST_HEIGHT);
    }

    int minFormationBars() {
        return whole(PatternTolerance.LEAST_WIDTH);
    }

    int maxFormationBars() {
        return whole(PatternTolerance.MOST_WIDTH);
    }

    double levelTolerance() {
        return value(PatternTolerance.LEVEL);
    }

    double flatSlope() {
        return value(PatternTolerance.FLAT);
    }

    double beyondBorder() {
        return value(PatternTolerance.BEYOND_BORDER);
    }

    double evenSwings() {
        return value(PatternTolerance.EVEN_SWINGS);
    }

    int touches() {
        return whole(PatternTolerance.TOUCHES);
    }

    double convergence() {
        return value(PatternTolerance.CONVERGENCE);
    }

    double leadIn() {
        return value(PatternTolerance.LEAD_IN);
    }

    int leastQuality() {
        return whole(PatternTolerance.LEAST_QUALITY);
    }

    int followBars() {
        return whole(PatternTolerance.FOLLOW_UP);
    }

    double poleAtr() {
        return value(PatternTolerance.POLE_HEIGHT);
    }

    int poleMaxBars() {
        return whole(PatternTolerance.POLE_WIDTH);
    }

    double flagRetrace() {
        return value(PatternTolerance.FLAG_RETRACE);
    }

    int cupMinBars() {
        return whole(PatternTolerance.CUP_WIDTH);
    }

    double handleRetrace() {
        return value(PatternTolerance.HANDLE_RETRACE);
    }

    int trendStrength() {
        return whole(PatternTolerance.TREND_STRENGTH);
    }
}
