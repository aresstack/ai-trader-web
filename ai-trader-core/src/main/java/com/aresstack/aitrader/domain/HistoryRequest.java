package com.aresstack.aitrader.domain;

import java.time.LocalDate;
import java.util.Objects;

public record HistoryRequest(LocalDate startDate, AggregationPeriod period) {
    public HistoryRequest {
        Objects.requireNonNull(startDate, "startDate");
        Objects.requireNonNull(period, "period");
    }

    public static HistoryRequest recentDays(int days, AggregationPeriod period) {
        if (days < 1 || days > 3650) throw new IllegalArgumentException("Days must be between 1 and 3650.");
        return new HistoryRequest(LocalDate.now().minusDays(days), period);
    }
}
