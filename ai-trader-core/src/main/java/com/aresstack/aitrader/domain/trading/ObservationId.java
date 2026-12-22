package com.aresstack.aitrader.domain.trading;

/** Identifies one strategy observation; the same unchanged setup keeps its id across ticks, reconnects and restarts. */
public record ObservationId(String value) {
    public ObservationId {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("ObservationId must not be blank.");
    }

    @Override public String toString() {
        return value;
    }
}
