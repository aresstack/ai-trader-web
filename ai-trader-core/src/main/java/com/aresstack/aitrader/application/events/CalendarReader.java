package com.aresstack.aitrader.application.events;

import java.time.LocalDate;
import java.util.List;

/**
 * The calendar as a person reads it: one item per date instead of one row per source, German time, plain names, and the
 * user's own securities marked. Everything that shows or tells dates reads them here, so a window, the start page and an
 * advisor say the same; {@link CalendarText} puts an item into words.
 *
 * <p>It answers from what the calendar has read so far and never waits for a source. A span of a year is worth a worker.
 */
public interface CalendarReader {
    /** Every date between two German days, both included, in the order of {@link CalendarItems#BY_TIME}. */
    List<CalendarItem> between(LocalDate from, LocalDate to);

    /** What the user holds or watches, with the underlyings of the products among it. */
    List<OwnValue> own();

    /** Tells which of the dates belong to a country, a part of the world, an index or a line of business. */
    default CalendarScope scope() {
        return CalendarScope.standard();
    }

    /**
     * Somebody has these days on the screen, and the calendar knows nothing about them yet: their reports and figures are
     * read before everything else. Returns at once; {@link #between} has them as soon as they are there.
     */
    default void readFirst(LocalDate from, LocalDate to) {
    }
}
