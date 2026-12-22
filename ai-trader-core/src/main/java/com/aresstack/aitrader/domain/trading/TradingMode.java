package com.aresstack.aitrader.domain.trading;

/**
 * Where a plan, a draft or a result lives. Every view names the mode; results of different
 * modes are never added up.
 */
public enum TradingMode {
    /** Synthetic data of the demo adapter. */
    DEMO("Demo"),
    /** Real market data, virtual executions: replay, scenario or shadow portfolio. */
    SIMULATION("Simulation"),
    /** Real market and account data; orders stay drafts until the user sends them himself. */
    LIVE("Live");

    private final String label;

    TradingMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
