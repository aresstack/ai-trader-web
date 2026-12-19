package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;

import java.util.List;
import java.util.Optional;

/**
 * Persists collected index data: the latest catalog and, per index, every composition snapshot
 * ever collected. Snapshots are appended, never overwritten, so changes stay traceable.
 */
public interface IndexDataStore {
    Optional<IndexCatalog> loadCatalog();

    void saveCatalog(IndexCatalog catalog);

    /** Newest snapshot of an index regardless of its status. */
    Optional<IndexComposition> latestComposition(String indexIsin);

    /** All snapshots of an index, newest first. */
    List<IndexComposition> compositionHistory(String indexIsin);

    void appendComposition(IndexComposition composition);
}
