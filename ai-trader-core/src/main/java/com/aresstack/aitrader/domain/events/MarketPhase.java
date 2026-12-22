package com.aresstack.aitrader.domain.events;

/** When on its day an event happens relative to the regular session of its home market. */
public enum MarketPhase {
    BEFORE_OPEN("vor Handelsbeginn"),
    DURING_SESSION("während des Handels"),
    AFTER_CLOSE("nach Handelsschluss"),
    /** The source names the day only. */
    UNKNOWN("Tageszeit unbekannt");

    private final String label;

    MarketPhase(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean known() {
        return this != UNKNOWN;
    }
}
