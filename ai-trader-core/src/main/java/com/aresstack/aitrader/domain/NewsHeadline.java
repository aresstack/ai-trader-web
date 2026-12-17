package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.util.List;

/**
 * @param instrumentIds provider tags linking the headline to instruments; empty when the
 *                      provider does not tag the headline
 */
public record NewsHeadline(String id, Instant time, String headline, String source, List<String> instrumentIds) {
    public NewsHeadline {
        instrumentIds = instrumentIds == null ? List.of() : List.copyOf(instrumentIds);
    }

    public NewsHeadline(String id, Instant time, String headline, String source) {
        this(id, time, headline, source, List.of());
    }

    public boolean mentions(String instrumentId) {
        return instrumentId != null && instrumentIds.stream().anyMatch(id -> id.equalsIgnoreCase(instrumentId));
    }
}
