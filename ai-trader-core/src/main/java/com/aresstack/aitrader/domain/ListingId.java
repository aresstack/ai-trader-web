package com.aresstack.aitrader.domain;

import java.util.Objects;

/** Identifies one provider listing without exposing its encoding to the domain. */
public record ListingId(String value) {
    public ListingId {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Listing ID must not be blank.");
        }
    }

    @Override public String toString() { return value; }
}
