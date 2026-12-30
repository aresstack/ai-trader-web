package com.aresstack.aitrader.domain.pullback;

/** Whether a stock fell on its own or was carried along. */
public enum PullbackNature {
    ALONE("allein"),
    WITH_SECTOR("mit der Branche"),
    WITH_MARKET("mit dem Markt"),
    /** No part explains most of the fall. */
    MIXED("teils mit dem Markt");

    private final String label;

    PullbackNature(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
