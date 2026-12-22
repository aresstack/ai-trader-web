package com.aresstack.aitrader.domain.trading.strategy;

/** Stable ids of the built-in strategies; stored in plans, runs and exports, so never rename one. */
public final class StrategyIds {
    /** Event-driven share rebound. */
    public static final String S1_EVENT_REBOUND = "s1-event-rebound";
    /** Index pullback inside a higher-level uptrend. */
    public static final String S2_TREND_PULLBACK = "s2-trend-pullback";
    /** Mean reversion at the lower Bollinger band, optional RSI filter. */
    public static final String S3_BAND_REVERSION = "s3-band-reversion";
    /** Breakout above resistance confirmed by a retest. */
    public static final String S4_BREAKOUT_RETEST = "s4-breakout-retest";
    /** Comparison of immediate, confirmed and retest entry for one thesis. */
    public static final String S5_ENTRY_COMPARISON = "s5-entry-comparison";
    public static final String E1_PARTIAL_PROFIT = "e1-partial-profit";
    public static final String E2_FAILED_BREAKOUT = "e2-failed-breakout";
    public static final String E3_NECKLINE_BREAK = "e3-neckline-break";
    public static final String E4_MONEY_STOP = "e4-money-stop";
    public static final String E4_PERCENT_STOP = "e4-percent-stop";
    public static final String E4_SWING_LOW = "e4-swing-low";
    public static final String E4_ATR_TRAIL = "e4-atr-trail";
    public static final String E4_TIME_REVIEW = "e4-time-review";
    public static final String E4_TIME_EXIT = "e4-time-exit";
    public static final String E5_THESIS_AND_DEADLINE = "e5-thesis-deadline";
    public static final String E6_PRIORITY = "e6-priority";

    private StrategyIds() {
    }
}
