package com.aresstack.aitrader.domain.trading;

/** Identifies one underlying, whatever product or venue trades it; concentration limits add up per underlying. */
public record UnderlyingId(String value) {
    public UnderlyingId {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("UnderlyingId must not be blank.");
    }

    @Override public String toString() {
        return value;
    }
}
