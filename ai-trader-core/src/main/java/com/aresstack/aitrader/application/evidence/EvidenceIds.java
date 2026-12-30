package com.aresstack.aitrader.application.evidence;

/**
 * The stable keys of the measured signals. For a pattern found in a chart, the analysis module's
 * {@code PatternSubjects.of(match)} picks the right one of the pattern keys.
 */
public final class EvidenceIds {
    private EvidenceIds() {
    }

    /**
     * A pattern at the moment it is recognised.
     *
     * @param patternId id of the pattern in the catalogue, e.g. {@code hammer}
     */
    public static String pattern(String patternId) {
        return "pattern/" + patternId;
    }

    /** A pattern that occurs in both directions and shows which one when it is recognised, e.g. a trend channel. */
    public static String pattern(String patternId, boolean upwards) {
        return pattern(patternId) + side(upwards);
    }

    /** A chart formation at the moment a close beyond its trigger line confirms it. */
    public static String breakout(String patternId) {
        return pattern(patternId) + "/breakout";
    }

    /** A chart formation that can break either way, at the moment it breaks upwards or downwards. */
    public static String breakout(String patternId, boolean upwards) {
        return breakout(patternId) + side(upwards);
    }

    /** A chart formation at the moment a close beyond the opposite level shows that it did not hold. */
    public static String failure(String patternId) {
        return pattern(patternId) + "/failure";
    }

    /**
     * A buy signal of a strategy.
     *
     * @param strategyId id of the strategy in the catalogue
     */
    public static String strategyBuy(String strategyId) {
        return "strategy/" + strategyId + "/buy";
    }

    /** A sell signal of a strategy. */
    public static String strategySell(String strategyId) {
        return "strategy/" + strategyId + "/sell";
    }

    /** A single moment at an indicator, e.g. {@code rsi/down} when the value falls below its lower line. */
    public static String indicator(String indicator, boolean upwards) {
        return "indicator/" + indicator + side(upwards);
    }

    /** A setback in the price, e.g. {@code day-loss-5}. */
    public static String pullback(String rule) {
        return "pullback/" + rule;
    }

    private static String side(boolean upwards) {
        return upwards ? "/up" : "/down";
    }
}
