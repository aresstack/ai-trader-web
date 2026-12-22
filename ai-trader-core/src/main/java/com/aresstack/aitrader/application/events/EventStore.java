package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.MarketEvent;

import java.util.List;

/** Keeps the calendar's observations between runs. Observations are appended in the order they were recorded. */
public interface EventStore {
    /** Everything the calendar needs to come back as it was. */
    record Data(List<MarketEvent> observations, List<EventCoverage> coverage) {
        public Data {
            observations = observations == null ? List.of() : List.copyOf(observations);
            coverage = coverage == null ? List.of() : List.copyOf(coverage);
        }

        public static Data empty() {
            return new Data(List.of(), List.of());
        }
    }

    Data load();

    void save(Data data);

    /** Keeps nothing; for tests and for a run without a data directory. */
    static EventStore none() {
        return new EventStore() {
            @Override public Data load() { return Data.empty(); }
            @Override public void save(Data data) { }
        };
    }
}
