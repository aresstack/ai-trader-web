package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.IndexCatalog;

/**
 * Reads a provider's public index overview. Implementations may drive a browser; callers must
 * not assume a broker session. Collection is slow and belongs on a background thread.
 */
public interface IndexCatalogPort {
    /** Progress callback for long collections: step, total steps, current label, items so far. */
    interface Progress {
        void report(int step, int total, String label, int collected);

        Progress NONE = (step, total, label, collected) -> { };
    }

    IndexCatalog collectCatalog(Progress progress);
}
