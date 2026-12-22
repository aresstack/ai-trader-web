package com.aresstack.aitrader.domain.trading.marketdata;

/** The visible quality rating of one source, best first. */
public enum PriceGrade {
    TRADABLE_LIVE("A", "handelbar, Echtzeit"),
    LIVE_INDICATIVE("B", "Echtzeit, indikativ"),
    DERIVED("C", "abgeleitet, nicht handelbar"),
    DELAYED("D", "verzögert"),
    STALE("E", "veraltet"),
    IMPLAUSIBLE("F", "unplausibel"),
    UNAVAILABLE("–", "nicht verfügbar");

    private final String mark;
    private final String label;

    PriceGrade(String mark, String label) {
        this.mark = mark;
        this.label = label;
    }

    /** One letter for a table cell. */
    public String mark() {
        return mark;
    }

    public String label() {
        return label;
    }
}
