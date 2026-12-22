package com.aresstack.aitrader.application.research.screener;

import java.util.Objects;

/**
 * Keeps results of slow runs from landing in the wrong place: a result only counts while the
 * profile it was requested for is still selected and no newer request for it has started.
 */
public final class ScreenerRequests {
    private String selected = "";
    private long counter;
    private long latest;

    /** A request for one profile; compare with {@link #current(Ticket)} when the result arrives. */
    public record Ticket(String profileId, long number) {
    }

    /** The user chose a profile; results of requests for other profiles are stale from now on. */
    public synchronized void select(String profileId) {
        selected = profileId == null ? "" : profileId;
    }

    public synchronized String selected() {
        return selected;
    }

    public synchronized Ticket begin(String profileId) {
        latest = ++counter;
        return new Ticket(Objects.requireNonNull(profileId, "profileId"), latest);
    }

    public synchronized boolean current(Ticket ticket) {
        return ticket.number() == latest && ticket.profileId().equals(selected);
    }
}
