package com.aresstack.aitrader.application.research.sectors;

import java.util.List;
import java.util.Objects;

/**
 * A stock universe the sector comparison and the market map can show. Universes are configuration:
 * a source answers for the ids it knows and reports the others as unavailable.
 */
public record MarketUniverse(String id, String label) {
    public static final MarketUniverse SP500 = new MarketUniverse("sp500", "S&P 500");
    public static final MarketUniverse NASDAQ100 = new MarketUniverse("nasdaq100", "Nasdaq 100");
    public static final MarketUniverse DAX = new MarketUniverse("dax", "DAX");
    public static final MarketUniverse MDAX = new MarketUniverse("mdax", "MDAX");

    public MarketUniverse {
        Objects.requireNonNull(id, "id");
        label = label == null || label.isBlank() ? id : label;
    }

    /** The standard profile first; further universes come from configuration. */
    public static List<MarketUniverse> defaults() {
        return List.of(SP500, NASDAQ100, DAX, MDAX);
    }
}
