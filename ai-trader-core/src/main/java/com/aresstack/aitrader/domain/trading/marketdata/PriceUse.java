package com.aresstack.aitrader.domain.trading.marketdata;

/** What a price is needed for; each use demands a different quality. */
public enum PriceUse {
    /** Indicators, screening, planning the next day: delayed and derived values are good enough. */
    ANALYSIS("Analyse"),
    /** Price alerts and signals during the session: current, but an indication may raise one. */
    ALERT("Kurswarnung"),
    /** Preparing an order: only a current, tradable venue quote. */
    ORDER("Orderentscheidung");

    private final String label;

    PriceUse(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
