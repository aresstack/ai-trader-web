package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventExposure;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.HoldingPeriod;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The events of one company set against a planned holding period, as known at one moment. Immutable:
 * a plan keeps the assessment it was made with; later knowledge goes into a new assessment and is
 * never written back.
 *
 * @param takenAt        when the assessment was made
 * @param events         the company's events that are not certainly over before the entry
 * @param reportKnown    false when the calendar knew no report today or ahead; the report risk is then unknown, not absent
 */
public record EventAssessment(Instant takenAt, EventSubject subject, HoldingPeriod holding, List<Item> events, boolean reportKnown) {
    /**
     * One event with the date known at the time.
     *
     * @param revision the event's revision at the time; a later revision means the date changed since
     */
    public record Item(String eventId, EventKind kind, EventSubject subject, EventTiming timing, EventStatus status,
                       EventSource source, int revision, EventExposure exposure) {
    }

    public EventAssessment {
        events = List.copyOf(events);
    }

    public Optional<Item> item(String eventId) {
        return events.stream().filter(item -> item.eventId().equals(eventId)).findFirst();
    }

    /**
     * Whether a report falls into the holding period: the strongest statement over all report dates,
     * unknown when the calendar knows no report ahead.
     */
    public EventExposure reportExposure() {
        List<EventExposure> reports = events.stream().filter(item -> item.kind() == EventKind.EARNINGS_RELEASE).map(Item::exposure).toList();
        if (reports.contains(EventExposure.INSIDE)) return EventExposure.INSIDE;
        if (reports.contains(EventExposure.POSSIBLY)) return EventExposure.POSSIBLY;
        if (!reportKnown || reports.contains(EventExposure.UNKNOWN)) return EventExposure.UNKNOWN;
        return EventExposure.OUTSIDE;
    }
}
