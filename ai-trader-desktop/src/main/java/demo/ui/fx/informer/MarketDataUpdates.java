package demo.ui.fx.informer;

import com.aresstack.aitrader.application.IndexAutoUpdate;
import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.domain.MarketIndex;
import demo.ui.fx.workspace.DesktopContext;

import java.time.Duration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * One automatic index update per index directory, shared by every open market overview and the
 * renewal in the background, so nothing is collected twice. Collections run on the context's worker.
 */
public final class MarketDataUpdates {
    private static final Map<IndexDirectory, IndexAutoUpdate> UPDATES = new WeakHashMap<>();
    /** The start of the program belongs to the windows. */
    private static final Duration AFTER_START = Duration.ofMinutes(2);

    private MarketDataUpdates() {
    }

    public static synchronized Optional<IndexAutoUpdate> of(DesktopContext context) {
        IndexDirectory directory = context.indices();
        if (directory == null) return Optional.empty();
        return Optional.of(UPDATES.computeIfAbsent(directory, key -> new IndexAutoUpdate(key, context.worker())));
    }

    /**
     * From now on the index lists renew themselves while the program runs, one index at a time: those of the markets that
     * screener, sectors and market map offer first, then those a watchlist follows, then all others.
     */
    public static void keepCurrent(DesktopContext context) {
        of(context).ifPresent(updates -> later(AFTER_START, context, updates));
    }

    private static void later(Duration pause, DesktopContext context, IndexAutoUpdate updates) {
        CompletableFuture.delayedExecutor(pause.toMillis(), TimeUnit.MILLISECONDS, context.worker()).execute(() -> {
            Duration next = pause;
            try {
                next = updates.renewOne(needed(context));
            } catch (RuntimeException failure) {
                System.getLogger(MarketDataUpdates.class.getName()).log(System.Logger.Level.WARNING, "Indexlisten nicht erneuert", failure);
                next = Duration.ofHours(1);
            } finally {
                later(next, context, updates);
            }
        });
    }

    private static Set<String> needed(DesktopContext context) {
        Set<String> names = context.research().find(IndexUniverses.class).stream().flatMap(markets -> markets.definitions().stream())
                .map(market -> market.index().toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        Set<String> isins = context.indices().catalog().indexes().stream().filter(index -> names.contains(index.name().toLowerCase(Locale.ROOT)))
                .map(MarketIndex::isin).collect(Collectors.toCollection(HashSet::new));
        if (context.watchlists() != null) context.watchlists().all().forEach(list -> list.index().ifPresent(link -> isins.add(link.indexIsin())));
        return isins;
    }
}
