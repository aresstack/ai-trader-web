package com.aresstack.aitrader.domain.evidence;

/** The kinds of signal whose track record is measured, in display order. */
public enum EvidenceFamily {
    PULLBACK("Rücksetzer"),
    CHART_PATTERN("Chartmuster"),
    CANDLE_PATTERN("Kerzenmuster"),
    INDICATOR("Indikatorsignale"),
    STRATEGY("Strategien");

    private final String label;

    EvidenceFamily(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
