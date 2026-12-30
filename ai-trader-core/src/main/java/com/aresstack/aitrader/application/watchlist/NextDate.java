package com.aresstack.aitrader.application.watchlist;

import java.time.LocalDate;
import java.util.Objects;

/**
 * The next date of a watched value.
 *
 * @param day    the day at the market it belongs to
 * @param text   what a narrow column shows, e.g. "Zahlen morgen"
 * @param detail the whole sentence, e.g. "Quartalszahlen am 28. Januar nach Handelsschluss."
 */
public record NextDate(LocalDate day, String text, String detail) implements Comparable<NextDate> {
    public NextDate {
        Objects.requireNonNull(day, "day");
        text = text == null ? "" : text;
        detail = detail == null || detail.isBlank() ? text : detail;
    }

    @Override public int compareTo(NextDate other) {
        return day.compareTo(other.day);
    }
}
