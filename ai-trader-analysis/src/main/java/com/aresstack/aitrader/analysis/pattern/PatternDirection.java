package com.aresstack.aitrader.analysis.pattern;

/**
 * How technical analysis traditionally reads a pattern. This is a description of the shape,
 * never a forecast: a bullish pattern says nothing certain about the next price.
 */
public enum PatternDirection {
    BULLISH("bullisch"),
    BEARISH("bärisch"),
    NEUTRAL("neutral");

    private final String label;

    PatternDirection(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
