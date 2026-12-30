package com.aresstack.aitrader.domain;

import java.math.BigDecimal;

/** Which way something went against what was said before, such as a verdict, a price target or an estimate. */
public enum Trend {
    UP, SAME, DOWN,
    /** There was nothing before, e.g. the first call of a house on a share. */
    NEW,
    /** The source does not say, and nothing is guessed. */
    UNKNOWN;

    /** From one value to the next; unknown when one of them is missing. */
    public static Trend between(BigDecimal before, BigDecimal now) {
        if (before == null || now == null) return UNKNOWN;
        int comparison = now.compareTo(before);
        return comparison > 0 ? UP : comparison < 0 ? DOWN : SAME;
    }
}
