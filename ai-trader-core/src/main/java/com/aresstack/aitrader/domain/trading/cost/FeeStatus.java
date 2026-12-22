package com.aresstack.aitrader.domain.trading.cost;

/** How sure a fee is; shown per order. Unknown never reads as free of charge. */
public enum FeeStatus {
    /** Stated by the broker's own non-binding cost information for exactly this order. */
    CONFIRMED("bestätigt"),
    /** Derived from a tariff rule or entered by the user. */
    ESTIMATED("geschätzt"),
    /** No rule applies, several contradict each other or the tariff is not verified. */
    UNKNOWN("unbekannt");

    private final String label;

    FeeStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
