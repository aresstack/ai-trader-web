package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;

/**
 * What stands behind the headline of one analyst's call: the reason and the house that gives it. Read one by one when
 * somebody wants to know. The text belongs to its agency: it is shown to the user and read by their advisors, no more.
 *
 * @param title       the headline, the same as {@link AnalystRating#note()} of the call
 * @param text        the reason in the agency's words, without its marks at both ends
 * @param disclosure  when the study appeared and the note on conflicts of interest; empty when there is none
 * @param source      the house written out as the page names it, e.g. "Demo Capital Markets"
 * @param date        day of the report, null when not shown
 * @param time        time of day of the report, null when not shown
 * @param house       how often the house was right and what else it says
 * @param collectedAt when this was read; the count of forecasts is of that day
 */
public record AnalystReport(String title, String text, String disclosure, String source, LocalDate date, LocalTime time, HouseRecord house, Instant collectedAt) {
    public AnalystReport {
        title = title == null ? "" : title;
        text = text == null ? "" : text;
        disclosure = disclosure == null ? "" : disclosure;
        source = source == null ? "" : source;
        house = house == null ? HouseRecord.UNKNOWN : house;
        Objects.requireNonNull(collectedAt, "collectedAt");
    }

    /** True when this is the report behind the call. */
    public boolean of(AnalystRating rating) {
        return !title.isEmpty() && title.equals(rating.note()) && (date == null || rating.date() == null || date.equals(rating.date()));
    }
}
