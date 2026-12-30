package com.aresstack.aitrader.domain.trading.strategy;

import java.util.List;
import java.util.Optional;

/**
 * Stable ids of the chart strategies from the catalogue of issue #37, and after them those on the
 * patterns of the chart, which that list does not have. Each exists twice: as an
 * entry strategy under the id below and as an exit strategy under {@link #exitOf(String)}, which
 * closes a long position on the rule's opposite signal. Stored in plans, runs and exports, so
 * never rename one.
 */
public final class CatalogStrategyIds {
    public static final String BAR_UP_DOWN = "k01-bar-up-down";
    public static final String BOLLINGER_DIRECTED = "k03-bollinger-directed";
    public static final String CONSECUTIVE_UP_DOWN = "k05-consecutive-up-down";
    public static final String INSIDE_BAR = "k07-inside-bar";
    public static final String KELTNER_CHANNELS = "k08-keltner-channels";
    public static final String MACD = "k09-macd";
    public static final String MOMENTUM = "k10-momentum";
    public static final String MA_CROSSOVER = "k11-ma-crossover";
    public static final String OUTSIDE_BAR = "k12-outside-bar";
    public static final String PARABOLIC_SAR = "k13-parabolic-sar";
    public static final String PIVOT_EXTENSION = "k14-pivot-extension";
    public static final String PIVOT_REVERSAL = "k15-pivot-reversal";
    public static final String PRICE_CHANNEL = "k16-price-channel";
    public static final String RSI = "k18-rsi";
    public static final String STOCHASTIC_SLOW = "k19-stochastic-slow";
    public static final String SUPERTREND = "k20-supertrend";
    public static final String TWO_MA_CROSSOVER = "k22-two-ma-crossover";
    public static final String VOLATILITY_EXPANSION = "k23-volatility-expansion";
    public static final String CANDLE_PATTERNS = "k24-candle-patterns";
    public static final String CHART_PATTERNS = "k25-chart-patterns";

    private static final List<String> ENTRIES = List.of(BAR_UP_DOWN, BOLLINGER_DIRECTED, CONSECUTIVE_UP_DOWN, INSIDE_BAR, KELTNER_CHANNELS,
            MACD, MOMENTUM, MA_CROSSOVER, OUTSIDE_BAR, PARABOLIC_SAR, PIVOT_EXTENSION, PIVOT_REVERSAL, PRICE_CHANNEL, RSI, STOCHASTIC_SLOW,
            SUPERTREND, TWO_MA_CROSSOVER, VOLATILITY_EXPANSION, CANDLE_PATTERNS, CHART_PATTERNS);

    private CatalogStrategyIds() {
    }

    /** The entry strategies, in the order of their numbers. */
    public static List<String> entries() {
        return ENTRIES;
    }

    /** Id of the exit strategy that closes a long position on the opposite signal of an entry strategy. */
    public static String exitOf(String entryId) {
        return "e-" + entryId;
    }

    /** The entry strategy whose counter signal an exit strategy sells on; empty for any other id. */
    public static Optional<String> entryOf(String exitId) {
        return exitId != null && exitId.startsWith("e-") && ENTRIES.contains(exitId.substring(2)) ? Optional.of(exitId.substring(2)) : Optional.empty();
    }

    /** Whether a strategy, buying or selling, goes by the patterns of the chart: which one it was differs from signal to signal. */
    public static boolean onPatterns(String id) {
        return List.of(CANDLE_PATTERNS, CHART_PATTERNS, exitOf(CANDLE_PATTERNS), exitOf(CHART_PATTERNS)).contains(id);
    }

    /** Number of the strategy: up to 23 the one in the list of issue #37. */
    public static int number(String id) {
        String entry = id.startsWith("e-") ? id.substring(2) : id;
        return Integer.parseInt(entry.substring(1, 3));
    }
}
