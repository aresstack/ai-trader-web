package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.domain.insider.InsiderTransaction;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Keeps the last valid report list per symbol and source. */
public interface InsiderStore {
    record Snapshot(String provider, Instant fetchedAt, List<InsiderTransaction> lines) {
        public Snapshot {
            lines = List.copyOf(lines);
        }
    }

    Optional<Snapshot> read(String symbol);

    void write(String symbol, Snapshot snapshot);

    static InsiderStore inMemory() {
        java.util.Map<String, Snapshot> values = new java.util.concurrent.ConcurrentHashMap<>();
        return new InsiderStore() {
            @Override public Optional<Snapshot> read(String symbol) { return Optional.ofNullable(values.get(symbol)); }
            @Override public void write(String symbol, Snapshot snapshot) { values.put(symbol, snapshot); }
        };
    }
}
