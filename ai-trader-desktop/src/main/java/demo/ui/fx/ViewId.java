package demo.ui.fx;

public enum ViewId {
    DEPOT("Depot"),
    WATCHLIST("Watchlist"),
    CHART("Chart"),
    ORDER("Order"),
    ORDERBOOK("Orderbuch"),
    NEWS("Nachrichten"),
    TIMESALES("Time & Sales"),
    LEVEL2("Level 2"),
    SEARCH("Suche"),
    CLOCK("Uhr");

    private final String displayName;

    ViewId(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
