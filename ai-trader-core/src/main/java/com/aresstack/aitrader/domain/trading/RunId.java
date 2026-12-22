package com.aresstack.aitrader.domain.trading;

/** Identifies one simulation or replay run; changed parameters always get a new id. */
public record RunId(String value) {
    public RunId {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("RunId must not be blank.");
    }

    @Override public String toString() {
        return value;
    }
}
