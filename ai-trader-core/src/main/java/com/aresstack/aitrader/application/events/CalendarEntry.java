package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One event as the calendar currently sees it across all sources.
 *
 * @param id             stable identifier of the event inside the calendar
 * @param timing         date and time in effect
 * @param status         reliability of the date; "verschoben" once a source moved its own date and does not confirm the new one
 * @param source         source the date comes from, with the time AiTrader came to know it
 * @param phaseSource    source that supplied the market phase when the date's source names none; empty otherwise
 * @param sources        every source that currently describes this event
 * @param conflict       contradiction between sources about the date; empty when they agree
 * @param firstKnown     the timing when the event was first seen
 * @param previous       the timing before the latest change; null when the event never changed
 * @param revision       counts changes of the timing in effect, 0 for an unchanged event
 * @param firstKnownAt   when AiTrader first came to know the event
 */
public record CalendarEntry(String id, EventKind kind, EventSubject subject, EventTiming timing, EventStatus status,
                            EventSource source, String phaseSource, List<EventSource> sources, String conflict,
                            String period, EventDetails details, EventTiming firstKnown, EventTiming previous,
                            int revision, Instant firstKnownAt) {
    /** Where an event lies relative to a moment. */
    public enum When {
        PAST("vergangen"), TODAY("heute"), UPCOMING("bevorstehend"), UNKNOWN("unbekannt");

        private final String label;

        When(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public CalendarEntry {
        sources = List.copyOf(sources);
        conflict = conflict == null ? "" : conflict;
        phaseSource = phaseSource == null ? "" : phaseSource;
    }

    /** Compared by calendar day in the event's market zone; an event without a date is unknown, never upcoming. */
    public When when(Instant now) {
        if (!timing.dated()) return When.UNKNOWN;
        LocalDate today = now.atZone(timing.marketZone()).toLocalDate();
        return timing.date().isBefore(today) ? When.PAST : timing.date().isEqual(today) ? When.TODAY : When.UPCOMING;
    }

    public boolean conflicting() {
        return !conflict.isEmpty();
    }

    public boolean rescheduled() {
        return previous != null && firstKnown.dated() && timing.dated() && !firstKnown.date().equals(timing.date());
    }
}
