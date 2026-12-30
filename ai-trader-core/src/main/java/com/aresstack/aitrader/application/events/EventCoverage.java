package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventKind;

import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;

/**
 * What a source claims to have covered: these kinds between these days. A day outside every
 * coverage is not known to be free of events.
 */
public record EventCoverage(String source, Set<EventKind> kinds, LocalDate from, LocalDate to, Instant observedAt) {
    public EventCoverage {
        java.util.Objects.requireNonNull(from, "from");
        java.util.Objects.requireNonNull(to, "to");
        kinds = kinds == null || kinds.isEmpty() ? EnumSet.noneOf(EventKind.class) : EnumSet.copyOf(kinds);
        source = source == null ? "" : source;
    }

    public boolean covers(EventKind kind, LocalDate day) {
        return kinds.contains(kind) && !day.isBefore(from) && !day.isAfter(to);
    }

    /** The same source on the same kinds, with at least one day in common. */
    boolean meets(EventCoverage other) {
        return source.equals(other.source) && kinds.equals(other.kinds) && !from.isAfter(other.to) && !to.isBefore(other.from);
    }
}
