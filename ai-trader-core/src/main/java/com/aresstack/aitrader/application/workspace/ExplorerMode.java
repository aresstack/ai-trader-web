package com.aresstack.aitrader.application.workspace;

import java.util.List;

/** Content of the market explorer sidebar. */
public enum ExplorerMode {
    WATCHLIST("Watchlist", true),
    SEARCH("Suche", true),
    PORTFOLIO("Depot", true),
    SECTORS("Branchen", false),
    INDICES("Indizes", false),
    SCREENER("Screener", false),
    HISTORY("Verlauf", false);

    private final String label;
    private final boolean available;

    ExplorerMode(String label, boolean available) {
        this.label = label;
        this.available = available;
    }

    public String label() {
        return label;
    }

    /** Modes without a confirmed data source are listed but not selectable. */
    public boolean available() {
        return available;
    }

    public static List<ExplorerMode> availableModes() {
        return List.of(values()).stream().filter(ExplorerMode::available).toList();
    }
}
