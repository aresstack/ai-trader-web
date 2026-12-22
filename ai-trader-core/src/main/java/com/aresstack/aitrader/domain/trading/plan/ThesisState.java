package com.aresstack.aitrader.domain.trading.plan;

/** Where the thesis of a plan version stands. Only {@link #ACTIVE} allows a new entry. */
public enum ThesisState {
    ACTIVE("aktiv"),
    /** The user declared it refuted; no entry, and an open position gets a thesis exit. */
    REFUTED("widerlegt"),
    /** The deadline passed without the expected move. */
    EXPIRED("Frist abgelaufen"),
    /** The plan is finished: position closed or plan dropped. */
    CLOSED("abgeschlossen");

    private final String label;

    ThesisState(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
