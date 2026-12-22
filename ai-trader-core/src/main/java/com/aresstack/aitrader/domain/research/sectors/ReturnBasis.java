package com.aresstack.aitrader.domain.research.sectors;

/** What a return includes; returns of different bases are not compared with each other. */
public enum ReturnBasis {
    /** Price change without distributions. */
    PRICE("Kursrendite"),
    /** Price change including distributions. */
    TOTAL("Gesamtrendite"),
    /** The source does not say. */
    UNKNOWN("Renditebasis unbekannt");

    private final String label;

    ReturnBasis(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
