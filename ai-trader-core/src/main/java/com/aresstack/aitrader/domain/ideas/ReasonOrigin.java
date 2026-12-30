package com.aresstack.aitrader.domain.ideas;

/** Where a reason comes from. Reasons of different origin count as independent of one another. */
public enum ReasonOrigin {
    CHART("Chart"),
    COMPANY("Unternehmen"),
    NEWS("Nachrichten und Politik"),
    SECTOR("Branche");

    private final String label;

    ReasonOrigin(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
