package com.aresstack.aitrader.domain.research.screener;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * An earnings date as a source states it. The raw text is always kept; a date is only set when
 * it could be determined without guessing, and a time of day is never invented: sources only say
 * whether the report comes before the US market opens or after it closes.
 *
 * @param raw          the source text, e.g. {@code Dec 22/b}; empty when the source showed nothing
 * @param date         the calendar day in {@link #US_MARKET}; null when unknown or the year is unclear
 * @param phase        market phase of the report
 * @param yearUnclear  true when the source gave no year and it could not be determined reliably
 */
public record EarningsDate(String raw, LocalDate date, Phase phase, boolean yearUnclear) {
    /** US earnings dates are calendar days of the US market. */
    public static final ZoneId US_MARKET = ZoneId.of("America/New_York");

    public enum Phase {
        BEFORE_OPEN("vor US-Handelsbeginn"), AFTER_CLOSE("nach US-Handelsschluss"), UNKNOWN("");

        private final String label;

        Phase(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Where a date lies relative to today's US trading day. */
    public enum Status {
        PAST("vergangen"), TODAY("heute"), UPCOMING("bevorstehend"), UNKNOWN("unbekannt");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public EarningsDate {
        raw = raw == null ? "" : raw.strip();
        phase = phase == null ? Phase.UNKNOWN : phase;
        if (date != null) yearUnclear = false;
    }

    public static EarningsDate unknown() {
        return new EarningsDate("", null, Phase.UNKNOWN, false);
    }

    public static EarningsDate of(LocalDate date, Phase phase) {
        return new EarningsDate("", date, phase, false);
    }

    public boolean known() {
        return date != null;
    }

    public Status status(LocalDate today) {
        if (date == null) return Status.UNKNOWN;
        if (date.isBefore(today)) return Status.PAST;
        return date.isEqual(today) ? Status.TODAY : Status.UPCOMING;
    }

    /** Calendar days from today to the date; negative for past dates. Only for known dates. */
    public long daysFrom(LocalDate today) {
        return ChronoUnit.DAYS.between(today, date);
    }
}
