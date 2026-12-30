package com.aresstack.aitrader.domain.events;

/** How reliable the date of an event is, as far as the source says. */
public enum EventStatus {
    /** The company or authority announced the date. */
    CONFIRMED("bestätigt"),
    /** The source derives the date, e.g. from earlier years. */
    ESTIMATED("geschätzt"),
    /** The date was moved after it had been known with another date. */
    POSTPONED("verschoben"),
    /** The source does not say how reliable the date is. */
    UNKNOWN("unbekannt"),
    /** The source listed the date before and does not any more: moved to a day it cannot be recognised on, or cancelled. */
    WITHDRAWN("nicht mehr genannt");

    private final String label;

    EventStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
