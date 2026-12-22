package com.aresstack.aitrader.domain.research.sectors;

/** The time windows sector comparison and market map offer. */
public enum ReturnPeriod {
    DAY("1 Tag", "1T"), WEEK("1 Woche", "1W"), MONTH("1 Monat", "1M");

    private final String label;
    private final String shortLabel;

    ReturnPeriod(String label, String shortLabel) {
        this.label = label;
        this.shortLabel = shortLabel;
    }

    public String label() {
        return label;
    }

    public String shortLabel() {
        return shortLabel;
    }
}
