package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record HistoricalDataSnapshot(Listing listing, AggregationPeriod period,
                                     List<Candle> candles, Instant expectedClosingTime,
                                     Instant lastAggregateEndTime) {
    public HistoricalDataSnapshot {
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(period, "period");
        candles = List.copyOf(candles);
    }
}
