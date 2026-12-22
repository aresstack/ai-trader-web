package com.aresstack.aitrader.domain.trading;

/** Identifies one trade plan across all its versions. */
public record PlanId(String value) {
    public PlanId {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("PlanId must not be blank.");
    }

    @Override public String toString() {
        return value;
    }
}
