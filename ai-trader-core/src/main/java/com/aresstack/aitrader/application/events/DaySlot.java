package com.aresstack.aitrader.application.events;

/**
 * The part of the day a date falls into for somebody who trades US shares from Germany: before New York
 * opens, while it trades, or after it has closed. Always meant in German time.
 */
public enum DaySlot {
    BEFORE_OPEN("Vor der Eröffnung"),
    SESSION("Während des Handels"),
    AFTER_CLOSE("Nach Schluss"),
    /** The source names the day only, or the date concerns the whole day. */
    UNTIMED("Ohne Uhrzeit");

    private final String label;

    DaySlot(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
