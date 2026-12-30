package com.aresstack.aitrader.domain.statistics;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

/**
 * What the other companies of a share's industry did during the last year, every one counting the same, next to the share
 * itself. Shows whether a move belongs to the share alone.
 *
 * @param industry  what was compared, e.g. "Halbleiter"; a whole sector where the industry has too few companies
 * @param companies how many other companies there are in it
 * @param days      share and industry on the share's trading days, the oldest first; at least two
 */
public record IndustryCourse(String isin, String industry, int companies, List<Day> days) {
    /** Both start at 100 on the first day. */
    public record Day(LocalDate day, double share, double industry) {
        public Day {
            Objects.requireNonNull(day, "day");
        }
    }

    public IndustryCourse {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(industry, "industry");
        days = List.copyOf(days);
        if (days.size() < 2) throw new IllegalArgumentException("too few days");
    }

    public LocalDate asOf() {
        return last().day();
    }

    /** Change of the industry over so many trading days in percent; empty when it is not known that far back. */
    public OptionalDouble industryChange(int sessions) {
        return known(sessions) ? OptionalDouble.of((last().industry() / before(sessions).industry() - 1) * 100) : OptionalDouble.empty();
    }

    /** The same for the share. */
    public OptionalDouble shareChange(int sessions) {
        return known(sessions) ? OptionalDouble.of((last().share() / before(sessions).share() - 1) * 100) : OptionalDouble.empty();
    }

    /** How much better the share did than its industry, in percentage points. */
    public OptionalDouble ahead(int sessions) {
        return known(sessions) ? OptionalDouble.of(shareChange(sessions).getAsDouble() - industryChange(sessions).getAsDouble()) : OptionalDouble.empty();
    }

    private boolean known(int sessions) {
        return sessions > 0 && sessions < days.size();
    }

    private Day last() {
        return days.get(days.size() - 1);
    }

    private Day before(int sessions) {
        return days.get(days.size() - 1 - sessions);
    }
}
