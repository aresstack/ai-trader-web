package com.aresstack.aitrader.domain.trading.data;

import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Master data of one product exactly as a provider page shows it: labels and cells verbatim. The
 * data package delivers the sheet; the derivative package interprets it and marks what it could
 * not verify. Nothing is derived here.
 *
 * @param fields the provider's labels with their cell texts, in page order
 */
public record ProductSheet(InstrumentRef product, Map<String, String> fields, String source, String sourceUrl,
                           Instant collectedAt) {
    public ProductSheet {
        Objects.requireNonNull(product, "product");
        fields = fields == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(fields));
        source = source == null ? "" : source;
        sourceUrl = sourceUrl == null ? "" : sourceUrl;
        Objects.requireNonNull(collectedAt, "collectedAt");
    }

    public String field(String label) {
        return fields.getOrDefault(label, "");
    }
}
