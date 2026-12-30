package com.aresstack.aitrader.application.timesales;

/**
 * Who was in a hurry in a trade: a buyer who paid what was asked, or a seller who took what was bid. No provider tells; it is
 * concluded from the price, see {@link QuoteTrail} and {@link TimeAndSalesProjection}.
 */
public enum TradeSide {
    BUYER("Kauf"), SELLER("Verkauf"), UNKNOWN("");

    private final String label;

    TradeSide(String label) {
        this.label = label;
    }

    /** One word for a list; empty when nobody can tell. */
    public String label() {
        return label;
    }
}
