package com.aresstack.aitrader.analysis.drawing;

/**
 * The chart that drawings belong to: one instrument on one trading venue.
 * Interval and range are deliberately not part of the scope, so drawings appear in every interval.
 */
public record DrawingScope(String instrumentId, String exchangeId) {
    public DrawingScope {
        if (instrumentId == null || instrumentId.isBlank()) throw new IllegalArgumentException("Instrument must not be blank.");
        exchangeId = exchangeId == null ? "" : exchangeId;
    }

    public static DrawingScope of(com.aresstack.aitrader.domain.Listing listing) {
        return new DrawingScope(listing.instrumentId(), listing.exchangeId());
    }

    /** Stable text key, e.g. for a map in a file. */
    public String key() {
        return instrumentId + "@" + exchangeId;
    }
}
