package com.aresstack.aitrader.application.evidence;

/** The stable keys of the measured signals. */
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

    /** A chart formation at the moment a close beyond its trigger line confirms it. */
    public static String breakout(String patternId) {
        return "pattern/" + patternId + "/breakout";
    }

    /** A chart formation that can break either way, at the moment it breaks upwards or downwards. */
    public static String breakout(String patternId, boolean upwards) {
        return breakout(patternId) + (upwards ? "/up" : "/down");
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

    /** A single moment at an indicator, e.g. {@code rsi-below-30}. */
    public static String indicator(String moment) {
        return "indicator/" + moment;
    }

    /** A setback in the price, e.g. {@code day-loss-5}. */
    public static String pullback(String rule) {
        return "pullback/" + rule;
    }
}
