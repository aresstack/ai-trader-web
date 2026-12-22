package com.aresstack.aitrader.domain.insider;

/** What a reported insider line is. Only {@link #PURCHASE} and {@link #SALE} are executed open-market trades. */
public enum InsiderTransactionType {
    PURCHASE("Kauf"),
    SALE("Verkauf"),
    /** Notice of an intended sale (Form 144); nothing was executed yet. */
    PLANNED_SALE("Geplanter Verkauf"),
    /** Exercise or conversion of options and similar rights; not a purchase of its own. */
    OPTION_EXERCISE("Optionsausübung"),
    /** Shares or rights granted by the company. */
    GRANT("Zuteilung"),
    /** Known kinds that are none of the above, e.g. tax withholding, gifts, returns to the issuer. */
    OTHER("Sonstiger Vorgang"),
    /** The source states a code this application does not know; it is shown as delivered. */
    UNKNOWN("Unbekannter Code");

    private final String label;

    InsiderTransactionType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean executedTrade() {
        return this == PURCHASE || this == SALE;
    }
}
