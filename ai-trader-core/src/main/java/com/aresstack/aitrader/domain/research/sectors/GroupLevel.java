package com.aresstack.aitrader.domain.research.sectors;

/** The two aggregation levels above a single stock. */
public enum GroupLevel {
    SECTOR("Sektor", "Sektoren"), INDUSTRY("Branche", "Branchen");

    private final String label;
    private final String plural;

    GroupLevel(String label, String plural) {
        this.label = label;
        this.plural = plural;
    }

    public String label() {
        return label;
    }

    public String plural() {
        return plural;
    }
}
