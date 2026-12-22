package com.aresstack.aitrader.domain.news;

/** What an item is about: one company, a sector or industry, or the market as a whole. */
public enum NewsScope {
    COMPANY("Unternehmen"),
    SECTOR("Branche"),
    MARKET("Gesamtmarkt");

    private final String label;

    NewsScope(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
