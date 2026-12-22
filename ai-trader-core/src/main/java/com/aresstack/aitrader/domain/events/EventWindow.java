package com.aresstack.aitrader.domain.events;

import java.time.Instant;
import java.util.Objects;

/**
 * The span of time in which an event happens as far as the source pins it down: one instant for a
 * documented time, otherwise the part of the day the market phase allows.
 */
public record EventWindow(Instant earliest, Instant latest) {
    public EventWindow {
        Objects.requireNonNull(earliest, "earliest");
        Objects.requireNonNull(latest, "latest");
        if (latest.isBefore(earliest)) throw new IllegalArgumentException("latest before earliest");
    }

    public boolean exact() {
        return earliest.equals(latest);
    }
}
