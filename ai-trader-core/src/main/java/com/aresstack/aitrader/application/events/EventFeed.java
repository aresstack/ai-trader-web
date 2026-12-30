package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.MarketEvent;

import java.util.List;

/**
 * What one source delivered for one request.
 *
 * @param coverage what the delivery covers; empty when the source cannot say
 * @param gaps     what was read but not to its end, e.g. a day whose list is longer than the source shows: what the
 *                 source claimed about it before no longer holds
 * @param warnings remarks for the user, e.g. columns that were missing
 * @param answered the source answered properly even if {@code events} is empty: nothing was due or
 *                 the days asked for have no events. Without it an empty delivery counts as a source
 *                 that came back with nothing
 * @param more     the request was not read to its end; the next load continues
 * @param problem  why the delivery is incomplete although it carries events, e.g. a later page was
 *                 refused; empty when it is whole
 */
public record EventFeed(List<MarketEvent> events, List<EventCoverage> coverage, List<EventCoverage> gaps, List<String> warnings, boolean answered,
                        boolean more, String problem) {
    public EventFeed {
        events = events == null ? List.of() : List.copyOf(events);
        coverage = coverage == null ? List.of() : List.copyOf(coverage);
        gaps = gaps == null ? List.of() : List.copyOf(gaps);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        problem = problem == null ? "" : problem.strip();
    }

    public EventFeed(List<MarketEvent> events, List<EventCoverage> coverage, List<String> warnings, boolean answered, boolean more, String problem) {
        this(events, coverage, List.of(), warnings, answered, more, problem);
    }

    public EventFeed(List<MarketEvent> events, List<EventCoverage> coverage, List<String> warnings, boolean answered, boolean more) {
        this(events, coverage, warnings, answered, more, "");
    }

    public EventFeed(List<MarketEvent> events, List<EventCoverage> coverage, List<String> warnings) {
        this(events, coverage, warnings, false, false, "");
    }

    public static EventFeed of(List<MarketEvent> events) {
        return new EventFeed(events, List.of(), List.of());
    }
}
