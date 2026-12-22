package com.aresstack.aitrader.application.events;

/**
 * A provider that delivers calendar events on request. Provider formats stay inside the adapter.
 * An implementation throws when it cannot deliver; it never returns invented or stale rows as new.
 * Slow; called from a worker thread.
 */
public interface EventCalendarSource {
    /** Provider name shown as the source of every event, e.g. "Finviz". */
    String name();

    EventFeed load(EventQuery query);
}
