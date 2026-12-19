package com.aresstack.aitrader.domain;

/** Where a news period is applied: by the data server or locally on a delivered snapshot. */
public enum NewsHistoryMode {
    /** The provider answers period queries itself; older news can be requested from the server. */
    SERVER_HISTORY("Server-Historie"),
    /** The provider delivers one snapshot; periods only filter that snapshot locally. */
    SNAPSHOT("Server-Snapshot, lokal gefiltert");

    private final String label;

    NewsHistoryMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
