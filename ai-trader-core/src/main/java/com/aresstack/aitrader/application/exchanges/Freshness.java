package com.aresstack.aitrader.application.exchanges;

/**
 * How current one venue's quote is. Only delivered data counts: a venue without a quote stays
 * {@link #WAITING}, never filled with prices from another venue.
 */
public enum Freshness {
    /** Quotes from the venue within the freshness window, quality not marked as delayed. */
    CURRENT("aktuell"),
    /** The provider marks the quality as delayed; prices may be several minutes old. */
    DELAYED("verzögert"),
    /** No quote time newer than the freshness window, e.g. an illiquid venue or a closed market. */
    STALE("veraltet"),
    /** Subscribed, nothing delivered yet. */
    WAITING("wartet"),
    /** The subscription for this venue failed; the other venues keep running. */
    FAILED("Fehler");

    private final String label;

    Freshness(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Usable for comparing prices: current or explicitly delayed data. */
    public boolean usable() {
        return this == CURRENT || this == DELAYED;
    }
}
