package com.aresstack.aitrader.analysis.strategy;

/** Finding codes of the strategy package, next to the shared ones in {@code Finding.Codes}. */
public final class StrategyCodes {
    public static final String UNKNOWN_STRATEGY = "STRATEGY_UNKNOWN";
    public static final String RULE_VERSION = "STRATEGY_RULE_VERSION";
    public static final String PARAMETER_UNKNOWN = "STRATEGY_PARAMETER_UNKNOWN";
    public static final String PARAMETER_RANGE = "STRATEGY_PARAMETER_RANGE";
    public static final String INTERVAL = "STRATEGY_INTERVAL";
    public static final String THESIS_REQUIRED = "STRATEGY_THESIS_REQUIRED";
    public static final String POSITION_REQUIRED = "STRATEGY_POSITION_REQUIRED";
    public static final String DIRECTION_UNSUPPORTED = "STRATEGY_DIRECTION_UNSUPPORTED";
    public static final String DATA_GAPS = "STRATEGY_DATA_GAPS";
    /** A confirmed entry was not passed on because later bars have closed since. */
    public static final String SIGNAL_EXPIRED = "STRATEGY_SIGNAL_EXPIRED";
    public static final String NO_RESISTANCE = "STRATEGY_NO_RESISTANCE";
    public static final String ENTRY_MISSED = "STRATEGY_ENTRY_MISSED";
    public static final String SKIPPED = "STRATEGY_SKIPPED";

    private StrategyCodes() {
    }
}
