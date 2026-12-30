package com.aresstack.aitrader.application.insider;

/** Which reports of insiders somebody wants to see. */
public enum InsiderChoice {
    /** What was bought and sold, and what is about to be sold. */
    TRADES("Käufe und Verkäufe"),
    PURCHASES("Nur Käufe"),
    /** Shares that belong to the pay, gifts and taxes as well. */
    ALL("Alle Meldungen");

    private final String label;

    InsiderChoice(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean takes(InsiderRow row) {
        return switch (this) {
            case TRADES -> row.deal().purchase() || row.deal().sale() || row.ahead();
            case PURCHASES -> row.deal().purchase();
            case ALL -> true;
        };
    }
}
