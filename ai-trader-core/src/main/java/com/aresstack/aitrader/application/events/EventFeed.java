package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.MarketEvent;

import java.util.List;

/**
 * What one source delivered for one request.
 *
 * @param coverage what the delivery covers; empty when the source cannot say
 * @param warnings remarks for the user, e.g. columns that were missing
 */
public record EventFeed(List<MarketEvent> events, List<EventCoverage> coverage, List<String> warnings) {
    public EventFeed {
        events = events == null ? List.of() : List.copyOf(events);
        coverage = coverage == null ? List.of() : List.copyOf(coverage);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public static EventFeed of(List<MarketEvent> events) {
        return new EventFeed(events, List.of(), List.of());
    }
}
