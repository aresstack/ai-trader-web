package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * Candles from a start until now. The start is a calendar day, or, where the day is too coarse,
 * an exact instant: the provider answers a range that is too long for its period with fewer or
 * coarser candles, so short periods need a start close to now. {@code startDate} is then the
 * day of that instant.
 */
public record HistoryRequest(LocalDate startDate, AggregationPeriod period, Instant start) {
    public HistoryRequest {
        Objects.requireNonNull(startDate, "startDate");
        Objects.requireNonNull(period, "period");
    }

    public HistoryRequest(LocalDate startDate, AggregationPeriod period) {
        this(startDate, period, null);
    }

    public static HistoryRequest from(Instant start, ZoneId zone, AggregationPeriod period) {
        Instant second = start.truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        return new HistoryRequest(second.atZone(zone).toLocalDate(), period, second);
    }

    /** The exact start: the given instant, else the beginning of the start day in the zone. */
    public Instant startInstant(ZoneId zone) {
        return start != null ? start : startDate.atStartOfDay(zone).toInstant();
    }

    public static HistoryRequest recentDays(int days, AggregationPeriod period) {
        if (days < 1 || days > 3650) throw new IllegalArgumentException("Days must be between 1 and 3650.");
        return new HistoryRequest(LocalDate.now().minusDays(days), period);
    }
}
