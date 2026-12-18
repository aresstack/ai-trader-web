package com.aresstack.aitrader.analysis.timeframe;

/** How the price axis of the multi-timeframe chart is scaled; the time axis is always relative. */
public enum TimeframeMode {
    /** Actual prices: compare historical price levels. */
    ABSOLUTE("Absoluter Kurs", "Absolut"),
    /** Deviation from the current price in percent: how far away history was from today. */
    RELATIVE_TO_CURRENT("Relativ zum aktuellen Kurs", "Relativ"),
    /** Development from each timeframe's own start in percent: compare the periods' performance. */
    PERFORMANCE("Performance", "Performance");

    private final String label;
    private final String shortLabel;

    TimeframeMode(String label, String shortLabel) {
        this.label = label;
        this.shortLabel = shortLabel;
    }

    public String label() {
        return label;
    }

    /** For a chip in a narrow footer; the menu shows the full label. */
    public String shortLabel() {
        return shortLabel;
    }

    public boolean percent() {
        return this != ABSOLUTE;
    }
}
