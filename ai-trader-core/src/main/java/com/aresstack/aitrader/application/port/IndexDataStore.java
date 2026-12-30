package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;

import java.util.List;
import java.util.Optional;

/**
 * Persists collected index data: the latest catalog and, per index, the composition snapshots.
 * Snapshots are appended, never overwritten, so changes stay traceable; of equal ones in a row a
 * store may keep only the first and the last.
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
