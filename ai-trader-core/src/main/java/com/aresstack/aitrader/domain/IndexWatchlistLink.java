package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Marks a watchlist as the mirror of an index: its entries follow the index's collected members
 * instead of being edited by hand. Manual watchlists carry no link and are never synchronised.
 *
 * @param indexIsin     ISIN of the index the list follows, the stable key
 * @param indexName     index name at the last synchronisation, for display
 * @param compositionAt collection time of the member snapshot the entries were taken from
 * @param syncedAt      when the entries were last brought in line with that snapshot
 */
public record IndexWatchlistLink(String indexIsin, String indexName, Instant compositionAt, Instant syncedAt) {
    public IndexWatchlistLink {
        Objects.requireNonNull(indexIsin, "indexIsin");
        if (indexIsin.isBlank()) throw new IllegalArgumentException("indexIsin is required.");
        indexName = indexName == null || indexName.isBlank() ? indexIsin : indexName;
        Objects.requireNonNull(compositionAt, "compositionAt");
        Objects.requireNonNull(syncedAt, "syncedAt");
    }
}
