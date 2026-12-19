package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One collection of a provider's index overview: when it was read, where from, and the indexes.
 *
 * @param source provider name, e.g. "Comdirect"
 */
public record IndexCatalog(Instant collectedAt, String source, String sourceUrl, List<MarketIndex> indexes) {
    public IndexCatalog {
        Objects.requireNonNull(collectedAt, "collectedAt");
        source = source == null ? "" : source;
        sourceUrl = sourceUrl == null ? "" : sourceUrl;
        indexes = indexes == null ? List.of() : List.copyOf(indexes);
    }

    public static IndexCatalog empty() {
        return new IndexCatalog(Instant.EPOCH, "", "", List.of());
    }

    public boolean isEmpty() {
        return indexes.isEmpty();
    }

    public Optional<MarketIndex> byIsin(String isin) {
        return indexes.stream().filter(index -> index.isin().equalsIgnoreCase(isin)).findFirst();
    }
}
