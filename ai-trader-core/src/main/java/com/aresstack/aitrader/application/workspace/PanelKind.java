package com.aresstack.aitrader.application.workspace;

/** Panel types available in the workspace area. */
public enum PanelKind {
    CHART("Chart"),
    QUOTE("Kurse"),
    NEWS("Nachrichten"),
    PORTFOLIO("Depot"),
    ORDERS("Orders"),
    WATCHLIST("Watchlist"),
    PERFORMANCE("Entwicklung");

    private final String label;

    PanelKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
