package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventExposure;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.HoldingPeriod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Sets planned holding periods against the calendar and checks them again whenever a date changes.
 * Each change of an event produces exactly one notice per watched holding period. The assessment a
 * watch started with stays as it was.
 */
public final class EventWatch implements AutoCloseable {
    private record Watched(String id, EventSubject subject, HoldingPeriod holding, EventAssessment original) {
    }

    private final EventCalendar calendar;
    private final Map<String, Watched> watches = new LinkedHashMap<>();
    private final Set<String> noticed = new HashSet<>();
    private final List<EventNotice> pending = new ArrayList<>();
    private final List<Consumer<EventNotice>> listeners = new CopyOnWriteArrayList<>();
    private final AutoCloseable subscription;

    public EventWatch(EventCalendar calendar) {
        this.calendar = java.util.Objects.requireNonNull(calendar, "calendar");
        this.subscription = calendar.onChange(this::changed);
    }

    /** What the calendar knows now about the company's events relative to the holding period. */
    public EventAssessment assess(EventSubject subject, HoldingPeriod holding) {
        var now = calendar.clock().instant();
        List<EventAssessment.Item> items = new ArrayList<>();
        for (CalendarEntry entry : calendar.eventsOf(subject)) {
            EventExposure exposure = EventExposure.of(entry.timing(), holding);
            // Events that are certainly over before the entry say nothing about this holding period.
            boolean overBefore = exposure == EventExposure.OUTSIDE
                    && entry.timing().window().map(window -> !window.latest().isAfter(holding.entry())).orElse(false);
            if (overBefore) continue;
            items.add(new EventAssessment.Item(entry.id(), entry.kind(), entry.subject(), entry.timing(), entry.status(),
                    entry.source(), entry.revision(), exposure));
        }
        String key = !subject.isin().isEmpty() ? subject.isin() : subject.symbol();
        boolean reportKnown = calendar.earnings(key, now).next().isPresent()
                || items.stream().anyMatch(item -> item.kind() == com.aresstack.aitrader.domain.events.EventKind.EARNINGS_RELEASE && item.timing().dated());
        return new EventAssessment(now, subject, holding, items, reportKnown);
    }

    /**
     * Starts watching a holding period under the caller's identifier, e.g. a plan id, and returns the
     * assessment at this moment. Watching the same identifier again replaces the holding period and
     * starts a new original assessment.
     */
    public synchronized EventAssessment watch(String watchId, EventSubject subject, HoldingPeriod holding) {
        EventAssessment original = assess(subject, holding);
        watches.put(watchId, new Watched(watchId, subject, holding, original));
        return original;
    }

    public synchronized void unwatch(String watchId) {
        watches.remove(watchId);
    }

    /** The assessment the watch started with; never updated. */
    public synchronized Optional<EventAssessment> original(String watchId) {
        return Optional.ofNullable(watches.get(watchId)).map(Watched::original);
    }

    /** The same holding period against what the calendar knows now. */
    public Optional<EventAssessment> current(String watchId) {
        Watched watched;
        synchronized (this) {
            watched = watches.get(watchId);
        }
        return watched == null ? Optional.empty() : Optional.of(assess(watched.subject(), watched.holding()));
    }

    /** Notices not yet taken; taking them empties the list. */
    public synchronized List<EventNotice> takeNotices() {
        List<EventNotice> taken = List.copyOf(pending);
        pending.clear();
        return taken;
    }

    /** Called once per notice, on the thread that recorded the change. */
    public AutoCloseable onNotice(Consumer<EventNotice> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void changed(List<EventChange> changes) {
        List<EventNotice> fresh = new ArrayList<>();
        synchronized (this) {
            for (EventChange change : changes) {
                for (Watched watched : watches.values()) {
                    if (!watched.subject().sameAs(change.subject())) continue;
                    if (!noticed.add(watched.id() + '|' + change.eventId() + '|' + change.revision())) continue;
                    EventExposure after = EventExposure.of(change.after(), watched.holding());
                    EventExposure before = change.before() == null ? null : EventExposure.of(change.before(), watched.holding());
                    // A newly known event far outside the holding period is no reason for a hint.
                    if (change.type() == EventChange.Type.ADDED && after == EventExposure.OUTSIDE) continue;
                    EventNotice notice = new EventNotice(watched.id(), change, before, after);
                    pending.add(notice);
                    fresh.add(notice);
                }
            }
        }
        for (EventNotice notice : fresh) {
            for (Consumer<EventNotice> listener : listeners) {
                try {
                    listener.accept(notice);
                } catch (RuntimeException ignored) {
                    // A failing listener must not swallow the notice for the others.
                }
            }
        }
    }

    @Override public void close() {
        try {
            subscription.close();
        } catch (Exception ignored) {
            // Removing a listener cannot fail in a way that matters here.
        }
    }
}
