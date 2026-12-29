package com.aresstack.aitrader.domain.context;

import java.time.LocalDate;

/**
 * One published interest rate on one day, as its publisher states it.
 *
 * @param id      stable id, e.g. {@code "UST10Y"} or {@code "SOFR"}
 * @param name    name for a reader, e.g. "US-Staatsanleihen 10 Jahre"
 * @param group   what kind of rate it is, e.g. "Renditen US-Staatsanleihen"
 * @param day     the day the rate is for
 * @param percent the rate in percent per year
 * @param note    what else the publisher states with it, e.g. the target range; may be empty
 */
public record RateQuote(String id, String name, String group, LocalDate day, double percent, String note) {
    public RateQuote {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Zins ohne Kennung.");
        if (day == null) throw new IllegalArgumentException("Zins ohne Tag.");
        name = name == null || name.isBlank() ? id : name.strip();
        group = group == null ? "" : group.strip();
        note = note == null ? "" : note.strip();
    }
}
