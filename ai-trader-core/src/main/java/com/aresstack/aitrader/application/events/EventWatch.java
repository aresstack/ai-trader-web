package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventExposure;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.HoldingPeriod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Sets planned holding periods against the calendar and checks them again whenever a date changes.
 * Each change of an event produces exactly one notice per watched holding period. The assessment a
 * watch started with stays as it was.
 *
 * <p>A report whose day is only guessed may come some days earlier or later, so it rather lies possibly
 * than certainly inside or outside; and a source that guesses another day than before is no news.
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
    private volatile Function<EventSubject, Optional<CalendarEntry>> forecast = company -> Optional.empty();

    public EventWatch(EventCalendar calendar) {
        this.calendar = java.util.Objects.requireNonNull(calendar, "calendar");
        this.subscription = calendar.onChange(this::changed);
    }

    /** Tells who estimates the next report of a company for which the calendar has none, see {@link ReportForecast#next}; it must answer at once. */
    public void setForecast(Function<EventSubject, Optional<CalendarEntry>> estimate) {
        forecast = estimate == null ? company -> Optional.empty() : estimate;
    }

    /** What the calendar knows now about the company's events relative to the holding period. */
    public EventAssessment assess(EventSubject subject, HoldingPeriod holding) {
        var now = calendar.clock().instant();
        List<CalendarEntry> events = new ArrayList<>(calendar.eventsOf(subject));
        forecast.apply(calendar.identified(subject)).ifPresent(events::add);
        List<EventAssessment.Item> items = new ArrayList<>();
        for (CalendarEntry entry : events) {
            EventExposure exposure = exposure(entry, holding);
            // Events that are certainly over before the entry say nothing about this holding period.
            boolean overBefore = exposure == EventExposure.OUTSIDE
                    && entry.timing().window().map(window -> !window.latest().isAfter(holding.entry())).orElse(false);
            if (overBefore) continue;
            items.add(new EventAssessment.Item(entry.id(), entry.kind(), entry.subject(), entry.timing(), entry.status(),
                    entry.source(), entry.revision(), exposure));
        }
        String key = !subject.isin().isEmpty() ? subject.isin() : subject.symbol();
        boolean reportKnown = calendar.earnings(key, now).next().isPresent()
                || items.stream().anyMatch(item -> item.kind() == EventKind.EARNINGS_RELEASE && item.timing().dated());
        return new EventAssessment(now, subject, holding, items, reportKnown);
    }

    private static EventExposure exposure(CalendarEntry entry, HoldingPeriod holding) {
        boolean guess = entry.kind() == EventKind.EARNINGS_RELEASE && entry.status() == EventStatus.ESTIMATED;
        return guess ? EventExposure.around(entry.timing(), ReportRhythm.AROUND_DAYS, holding) : EventExposure.of(entry.timing(), holding);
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
        if (changes.isEmpty()) return;
        List<Watched> watching;
        synchronized (this) {
            watching = List.copyOf(watches.values());
        }
        List<EventNotice> fresh = new ArrayList<>();
        for (Watched watched : watching) {
            // Asked by ISIN the calendar also finds what a source names by the ticker only.
            Map<String, CalendarEntry> events = new HashMap<>();
            calendar.eventsOf(watched.subject()).forEach(entry -> events.put(entry.id(), entry));
            for (EventChange change : changes) {
                CalendarEntry entry = events.get(change.eventId());
                // A guess is no news: the assessment names the day to reckon with, and that need not be the one this source guesses.
                if (entry == null || entry.status() == EventStatus.ESTIMATED) continue;
                EventExposure after = EventExposure.of(change.after(), watched.holding());
                EventExposure before = change.before() == null ? null : change.type() != EventChange.Type.CORRECTED ? EventExposure.of(change.before(), watched.holding())
                        : EventExposure.around(change.before(), ReportRhythm.AROUND_DAYS, watched.holding());
                // A newly known event far outside the holding period is no reason for a hint.
                if (change.type() == EventChange.Type.ADDED && after == EventExposure.OUTSIDE) continue;
                EventNotice notice = new EventNotice(watched.id(), change, before, after);
                synchronized (this) {
                    if (!noticed.add(watched.id() + '|' + change.eventId() + '|' + change.revision())) continue;
                    pending.add(notice);
                }
                fresh.add(notice);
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
