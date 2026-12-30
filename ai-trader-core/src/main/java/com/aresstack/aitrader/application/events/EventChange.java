package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;

import java.time.Instant;

/**
 * One change of an event's timing in effect. Each change has its own revision, so whoever reacts to
 * changes can react exactly once per change.
 *
 * @param before  timing before; null for a newly known event
 * @param knownAt when the source reported the new timing
 */
public record EventChange(String eventId, int revision, Type type, EventKind kind, EventSubject subject,
                          EventTiming before, EventTiming after, Instant knownAt, String source) {
    public enum Type {
        /** The event was not known before. */
        ADDED,
        /** The day or the documented time moved. */
        RESCHEDULED,
        /** The day had only been guessed and is another one. */
        CORRECTED,
        /** The day stays; market phase or time became known. */
        REFINED
    }
}
