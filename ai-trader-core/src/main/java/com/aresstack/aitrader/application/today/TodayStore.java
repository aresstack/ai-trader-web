package com.aresstack.aitrader.application.today;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Keeps what the user arranged on the page and what the cards showed last, so that the page is there at once at the next start. */
public interface TodayStore {
    /** The last content of a card and when it was read. */
    record Stored(TodayContent content, Instant at) {
    }

    /** Empty when nothing was ever stored. */
    Optional<TodaySettings> settings();

    void save(TodaySettings settings);

    /** By the key of the card; empty when nothing was ever stored or it cannot be read. */
    Map<String, Stored> contents();

    void save(Map<String, Stored> contents);

    /** Forgets everything at the end of the program. */
    static TodayStore inMemory() {
        return new TodayStore() {
            private TodaySettings settings;
            private Map<String, Stored> contents = Map.of();

            @Override public synchronized Optional<TodaySettings> settings() { return Optional.ofNullable(settings); }
            @Override public synchronized void save(TodaySettings changed) { settings = changed; }
            @Override public synchronized Map<String, Stored> contents() { return contents; }
            @Override public synchronized void save(Map<String, Stored> changed) { contents = new LinkedHashMap<>(changed); }
        };
    }
}
