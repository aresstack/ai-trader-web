package com.aresstack.aitrader.domain.trading.cost;

/**
 * Why a planned order exists. Risk-reducing intents stay available whatever a cost, volume or
 * buy-limit check says; the order in which competing sell intents win is {@link #priority()}.
 */
public enum OrderIntent {
    ENTRY("Einstieg", false, 9),
    /** The issuer ends the product (barrier, maturity): nothing else may hold the pieces back. */
    PRODUCT_TERMINATION("Produktende", true, 1),
    /** Loss limit, stop or emergency exit. */
    RISK_EXIT("Risikoverkauf", true, 2),
    /** The thesis is refuted or its deadline passed. */
    THESIS_EXIT("These widerlegt", true, 3),
    /** Planned holding time is over. */
    TIME_EXIT("Zeitausstieg", true, 4),
    /** A chart pattern warns, e.g. a second failed breakout or a broken neckline. */
    PATTERN_EXIT("Chartsignal", true, 5),
    PARTIAL_PROFIT("Teilgewinn", false, 6),
    PROFIT_TARGET("Gewinnziel", false, 7),
    /** A sale the user plans without a rule behind it. */
    MANUAL_EXIT("Manueller Verkauf", false, 8);

    private final String label;
    private final boolean riskReducing;
    private final int priority;

    OrderIntent(String label, boolean riskReducing, int priority) {
        this.label = label;
        this.riskReducing = riskReducing;
        this.priority = priority;
    }

    public String label() {
        return label;
    }

    /** Whether cost hints, volume targets and exhausted buy limits must never block or delay it. */
    public boolean riskReducing() {
        return riskReducing;
    }

    /** Lower wins when several sell intents compete for the same pieces. */
    public int priority() {
        return priority;
    }

    public boolean sells() {
        return this != ENTRY;
    }
}
