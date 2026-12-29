package com.aresstack.aitrader.analysis.sound;

/** The scale the market music plays in. It follows the trend of the market, never the user's own position. */
public enum Tonality {
    /** No trend: a scale without a third, neither major nor minor. */
    NEUTRAL,
    /** Uptrend. */
    MAJOR,
    /** Downtrend. */
    MINOR
}
