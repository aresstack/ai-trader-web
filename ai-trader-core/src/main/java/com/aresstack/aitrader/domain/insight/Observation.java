package com.aresstack.aitrader.domain.insight;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One value in the data store: what was observed about what, by which source, and when. The three times are kept
 * apart because an analysis of the past may only use what was known then: when the value applied, when the source
 * published it, and when it reached this store.
 *
 * @param sourceId    the data source, see {@link DataSource}
 * @param layer       whether the value is the source's own or was computed here
 * @param subject     what it is about, e.g. {@code isin:US0378331005} or {@code country:US}
 * @param metric      what was measured, e.g. {@code close}, {@code return_1m} or {@code headline}
 * @param number      the value when it is a number; null otherwise
 * @param text        the value when it is text, e.g. a headline; empty otherwise
 * @param unit        unit or currency as the source states it; empty when it has none
 * @param observedAt  the moment or day the value applies to
 * @param publishedAt when the source published it; null when the source does not say
 * @param importedAt  when it was written to this store
 */
public record Observation(String sourceId, Layer layer, String subject, String metric, BigDecimal number, String text,
                          String unit, Instant observedAt, Instant publishedAt, Instant importedAt) {
    public enum Layer {
        /** As delivered by the source. */
        SOURCE,
        /** Computed from source values by a method of the catalogue. */
        DERIVED
    }

    public Observation {
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(metric, "metric");
        Objects.requireNonNull(observedAt, "observedAt");
        Objects.requireNonNull(importedAt, "importedAt");
        layer = layer == null ? Layer.SOURCE : layer;
        text = text == null ? "" : text;
        unit = unit == null ? "" : unit;
    }
}
