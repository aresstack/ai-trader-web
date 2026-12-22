package com.aresstack.aitrader.application.events;

import java.time.Instant;

/**
 * How the last retrieval from one source went. A failed or empty retrieval never removes what was
 * read before; the state says so instead.
 *
 * @param lastSuccess when the source last delivered events; null when it never did
 */
public record SourceState(String name, Status status, Instant lastAttempt, Instant lastSuccess, String message) {
    public enum Status {
        /** Delivered events. */
        OK,
        /** Delivered nothing although events were known before; the earlier state is kept. */
        EMPTY_KEPT,
        /** Delivered nothing and nothing was known before. */
        EMPTY,
        /** The retrieval failed; the earlier state is kept. */
        FAILED
    }

    public boolean warning() {
        return status == Status.EMPTY_KEPT || status == Status.FAILED;
    }
}
