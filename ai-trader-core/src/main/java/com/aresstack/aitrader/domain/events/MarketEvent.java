package com.aresstack.aitrader.domain.events;

import java.util.Objects;

/**
 * One event as one source described it at one time. Observations are never edited; a later
 * observation of the same event with another date is how a postponement becomes visible.
 *
 * @param period  what the event refers to when the source says so, e.g. "Q2 2027"; empty otherwise
 * @param details figures of the event; {@link EventDetails#NONE} when the source has none
 */
public record MarketEvent(EventKind kind, EventSubject subject, EventTiming timing, EventStatus status, EventSource source,
                          String period, EventDetails details) {
    public MarketEvent {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(timing, "timing");
        Objects.requireNonNull(source, "source");
        status = status == null ? EventStatus.UNKNOWN : status;
        period = period == null ? "" : period.strip();
        details = details == null ? EventDetails.NONE : details;
    }

    /** A report date without figures, as a screener row or a calendar list shows it. */
    public static MarketEvent earnings(EventSubject subject, EventTiming timing, EventStatus status, EventSource source) {
        return new MarketEvent(EventKind.EARNINGS_RELEASE, subject, timing, status, source, "", EventDetails.NONE);
    }

    public static MarketEvent of(EventKind kind, EventSubject subject, EventTiming timing, EventStatus status, EventSource source) {
        return new MarketEvent(kind, subject, timing, status, source, "", EventDetails.NONE);
    }

    public MarketEvent withDetails(EventDetails newDetails) {
        return new MarketEvent(kind, subject, timing, status, source, period, newDetails);
    }

    public MarketEvent withPeriod(String newPeriod) {
        return new MarketEvent(kind, subject, timing, status, source, newPeriod, details);
    }

    public MarketEvent withSubject(EventSubject newSubject) {
        return new MarketEvent(kind, newSubject, timing, status, source, period, details);
    }

    /**
     * This statement together with what the same source said about the same day before. A table that names the day without
     * saying how sure it is, like that of a screener, takes back neither that the day is guessed nor what is expected.
     */
    public MarketEvent completedBy(MarketEvent before) {
        if (status != EventStatus.UNKNOWN || before.status == EventStatus.WITHDRAWN || !timing.dated() || !timing.date().equals(before.timing.date())) return this;
        boolean nothingNew = before.status == EventStatus.ESTIMATED || !timing.phase().known() || timing.sameMoment(before.timing);
        return new MarketEvent(kind, subject, nothingNew ? before.timing : timing, before.status, source, period.isEmpty() ? before.period : period,
                details instanceof EventDetails.None ? before.details : details);
    }
}
