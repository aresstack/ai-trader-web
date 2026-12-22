package com.aresstack.aitrader.application.news;

import java.time.Instant;

/**
 * Outcome of one source's load.
 *
 * @param status  whether the list is fresh, the last valid state or missing
 * @param message reason for a failure or a stale list; empty when fresh
 * @param asOf    when the delivered list was fetched; null when nothing was delivered
 */
public record NewsSourceState(Status status, String message, Instant asOf) {
    public enum Status {
        /** Freshly loaded. */
        OK,
        /** The load failed or came back empty; the list is the last valid state. */
        STALE,
        /** The load failed and no earlier state exists. */
        FAILED,
        /** The source was not asked, e.g. because it is not set up or the session is closed. */
        OFF
    }

    public NewsSourceState {
        message = message == null ? "" : message;
    }

    public static NewsSourceState ok(Instant asOf) {
        return new NewsSourceState(Status.OK, "", asOf);
    }

    public static NewsSourceState stale(String message, Instant asOf) {
        return new NewsSourceState(Status.STALE, message, asOf);
    }

    public static NewsSourceState failed(String message) {
        return new NewsSourceState(Status.FAILED, message, null);
    }

    public static NewsSourceState off(String message) {
        return new NewsSourceState(Status.OFF, message, null);
    }

    public boolean ok() {
        return status == Status.OK;
    }
}
