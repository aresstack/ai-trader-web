package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * Trades of one listing from {@code start} until now, at most {@code limit} entries.
 *
 * <p>The broker's web widget asks for 2000 trades; that is the widget's choice, not a proven
 * server limit. A full answer may therefore miss older trades of the window.
 */
public record TickHistoryRequest(Instant start, int limit) {
    public static final int DEFAULT_LIMIT = 2000;

    public TickHistoryRequest {
        Objects.requireNonNull(start, "start");
        if (limit < 1) throw new IllegalArgumentException("Limit must be positive.");
    }

    public static TickHistoryRequest of(TimeAndSalesWindow window, ZonedDateTime now) {
        return new TickHistoryRequest(window.start(now), DEFAULT_LIMIT);
    }
}
