package demo.ui.fx.informer;

import com.aresstack.aitrader.application.IndexAutoUpdate;
import com.aresstack.aitrader.application.IndexDirectory;
import demo.ui.fx.workspace.DesktopContext;

import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * One automatic index update per index directory, shared by every open market overview so two
 * panels never collect the same data twice. Collections run on the context's worker.
 */
public final class MarketDataUpdates {
    private static final Map<IndexDirectory, IndexAutoUpdate> UPDATES = new WeakHashMap<>();

    private MarketDataUpdates() {
    }

    public static synchronized Optional<IndexAutoUpdate> of(DesktopContext context) {
        IndexDirectory directory = context.indices();
        if (directory == null) return Optional.empty();
        return Optional.of(UPDATES.computeIfAbsent(directory, key -> new IndexAutoUpdate(key, context.worker())));
    }
}
