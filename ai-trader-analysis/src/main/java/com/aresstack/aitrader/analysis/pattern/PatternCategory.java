package com.aresstack.aitrader.analysis.pattern;

/** The three groups a pattern can be chosen from. */
public enum PatternCategory {
    CHART("Chartformationen"),
    CANDLE("Kerzenmuster"),
    TREND("Trenderkennung");

    private final String label;

    PatternCategory(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
