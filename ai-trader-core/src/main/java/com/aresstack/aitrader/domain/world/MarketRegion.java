package com.aresstack.aitrader.domain.world;

/** The three trading sessions that hand the day over to each other around the globe. */
public enum MarketRegion {
    ASIA_PACIFIC("Asien-Pazifik"),
    EUROPE_AFRICA("Europa & Afrika"),
    AMERICAS("Amerika");

    private final String label;

    MarketRegion(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
