package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

/**
 * Relative news period ending now, anchored at local midnight like the original ProTrader ranges.
 * A period only selects from what a provider delivers; it never implies that older news exist.
 */
public enum NewsPeriod {
    TODAY("Heute"),
    SINCE_YESTERDAY("Seit gestern"),
    THREE_DAYS("3 Tage"),
    ONE_WEEK("1 Woche"),
    TWO_WEEKS("2 Wochen"),
    ONE_MONTH("1 Monat"),
    ALL("Alle");

    private final String label;

    NewsPeriod(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** First instant inside the period (inclusive); empty for {@link #ALL}. */
    public Optional<Instant> start(Instant now, ZoneId zone) {
        LocalDate today = now.atZone(zone).toLocalDate();
        LocalDate first = switch (this) {
            case TODAY -> today;
            case SINCE_YESTERDAY -> today.minusDays(1);
            case THREE_DAYS -> today.minusDays(2);
            case ONE_WEEK -> today.minusDays(6);
            case TWO_WEEKS -> today.minusDays(13);
            case ONE_MONTH -> today.minusMonths(1);
            case ALL -> null;
        };
        return first == null ? Optional.empty() : Optional.of(first.atStartOfDay(zone).toInstant());
    }
}
