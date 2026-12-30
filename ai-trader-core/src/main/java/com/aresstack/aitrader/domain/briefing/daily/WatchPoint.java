package com.aresstack.aitrader.domain.briefing.daily;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;

/**
 * Something a report said to keep an eye on, together with what would have to happen for it to come true. A
 * later report looks it up again in the data and says what became of it.
 *
 * @param kind     what is looked up, and how
 * @param subject  whom it is about, e.g. "DAX" or "US-Verbraucherpreise"
 * @param names    every way to call the subject
 * @param key      where to look it up: the id of a date, of a security or the code of a country
 * @param mark     the level or value that decides; null when only the direction does
 * @param text     the sentence of the report that named it
 * @param expected what was expected, as the end of a sentence, e.g. "ein schwacher Tag"
 * @param day      the day it is about
 * @param until    from this time of that day on there is nothing left to watch for, by German clocks: the figure is out, or
 *                 the exchange trades and everybody sees how the day goes; null when nobody knows more than the day
 */
public record WatchPoint(Kind kind, String subject, List<String> names, String key, BigDecimal mark, String text,
                         String expected, LocalDate day, LocalTime until) {
    public enum Kind {
        /** A date of the calendar: a figure comes in as expected, or something is decided that no figure tells. */
        RELEASE,
        /** A company publishes its results. */
        RESULTS,
        /** A market rises that day. */
        MARKET_UP,
        /** A market falls that day. */
        MARKET_DOWN,
        /** A price stays above the mark. */
        HOLDS_ABOVE,
        /** The value of a move recovers: it rises that day. */
        RECOVERS
    }

    public WatchPoint {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(day, "day");
        subject = subject == null ? "" : subject.strip();
        names = names == null || names.isEmpty() ? List.of(subject) : List.copyOf(names);
        key = key == null ? "" : key.strip();
        text = text == null ? "" : text.strip();
        expected = expected == null ? "" : expected.strip();
    }

    /** Whether it is still to come at this moment, by German clocks. */
    public boolean ahead(LocalDateTime now) {
        return now.isBefore(until == null ? day.plusDays(1).atStartOfDay() : day.atTime(until));
    }
}
