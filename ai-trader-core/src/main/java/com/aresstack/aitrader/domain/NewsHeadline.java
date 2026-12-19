package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.util.List;

/**
 * @param instrumentIds provider tags linking the headline to instruments; empty when the
 *                      provider does not tag the headline
 * @param countryIds    provider country or region tags, verbatim; empty when the provider sends none
 */
public record NewsHeadline(String id, Instant time, String headline, String source, List<String> instrumentIds,
                           List<String> countryIds) {
    public NewsHeadline {
        source = source == null ? "" : source;
        instrumentIds = instrumentIds == null ? List.of() : List.copyOf(instrumentIds);
        countryIds = countryIds == null ? List.of() : List.copyOf(countryIds);
    }

    public NewsHeadline(String id, Instant time, String headline, String source, List<String> instrumentIds) {
        this(id, time, headline, source, instrumentIds, List.of());
    }

    public NewsHeadline(String id, Instant time, String headline, String source) {
        this(id, time, headline, source, List.of(), List.of());
    }

    public boolean mentions(String instrumentId) {
        return instrumentId != null && instrumentIds.stream().anyMatch(id -> id.equalsIgnoreCase(instrumentId));
    }
}
