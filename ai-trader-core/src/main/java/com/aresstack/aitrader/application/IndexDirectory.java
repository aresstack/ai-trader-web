package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexDataStore;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.MarketIndex;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Index catalog and compositions for the application: serves stored data immediately and
 * refreshes it from the provider on request. Refreshes run on the caller's thread, so callers
 * schedule them on a worker; listeners are told about every change.
 *
 * <p>Provider independent: the ports may be backed by any public or authenticated source.
 */
public final class IndexDirectory {
    /** A list that shrinks more than this at once was not read to its end. */
    private static final double CLEARLY_FEWER = 0.9;

    private final IndexCatalogPort catalogPort;
    private final IndexMembersPort membersPort;
    private final IndexDataStore store;
    private final List<Consumer<Event>> listeners = new CopyOnWriteArrayList<>();

    /** What changed, so views refresh only what they show. */
    public sealed interface Event {
        record CatalogUpdated(IndexCatalog catalog) implements Event { }

        record CompositionUpdated(IndexComposition composition, Optional<IndexComposition.Change> change) implements Event { }

        record Progress(String label, int step, int total) implements Event { }

        record Failed(String message) implements Event { }
    }

    public IndexDirectory(IndexCatalogPort catalogPort, IndexMembersPort membersPort, IndexDataStore store) {
        this.catalogPort = Objects.requireNonNull(catalogPort, "catalogPort");
        this.membersPort = Objects.requireNonNull(membersPort, "membersPort");
        this.store = Objects.requireNonNull(store, "store");
    }

    public Subscription observe(Consumer<Event> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public IndexCatalog catalog() {
        return store.loadCatalog().orElse(IndexCatalog.empty());
    }

    /**
     * The members of an index as far as they are known: the newest list. A reading that failed, found nothing or only a
     * part of the members does not hide a better list from before.
     */
    public Optional<IndexComposition> composition(String indexIsin) {
        IndexComposition best = null;
        for (IndexComposition reading : store.compositionHistory(indexIsin)) {
            if (best == null || better(reading, best)) best = reading;
        }
        return Optional.ofNullable(best);
    }

    private static boolean better(IndexComposition earlier, IndexComposition than) {
        if (than.members().isEmpty()) return !earlier.members().isEmpty();
        return !than.complete() && than.members().size() < CLEARLY_FEWER * earlier.members().size();
    }

    /** What the provider answered when it was last asked for the members; its time says how old the knowledge is. */
    public Optional<IndexComposition> lastReading(String indexIsin) {
        return store.latestComposition(indexIsin);
    }

    public List<IndexComposition> history(String indexIsin) {
        return store.compositionHistory(indexIsin);
    }

    /** Collect the provider's index overview and store it; returns the new catalog. */
    public IndexCatalog refreshCatalog() {
        try {
            IndexCatalog catalog = catalogPort.collectCatalog((step, total, label, collected) ->
                    emit(new Event.Progress(label + " · " + collected + " Indizes", step, total)));
            store.saveCatalog(catalog);
            emit(new Event.CatalogUpdated(catalog));
            return catalog;
        } catch (RuntimeException failure) {
            emit(new Event.Failed(message(failure)));
            throw failure;
        }
    }

    /**
     * Collect the members of one index, keep the snapshot and report what changed against the
     * previous COMPLETE snapshot. Incomplete results are stored too, flagged as such.
     */
    public IndexComposition refreshComposition(String indexIsin) {
        MarketIndex index = catalog().byIsin(indexIsin)
                .orElseThrow(() -> new IllegalArgumentException("Index nicht im Katalog: " + indexIsin));
        try {
            IndexComposition previous = store.compositionHistory(indexIsin).stream()
                    .filter(IndexComposition::complete).findFirst().orElse(null);
            IndexComposition composition = membersPort.collectMembers(index);
            store.appendComposition(composition);
            Optional<IndexComposition.Change> change = Optional.empty();
            if (previous != null && composition.complete()) {
                IndexComposition.Change diff = membersPort.compare(previous, composition);
                if (!diff.empty()) change = Optional.of(diff);
            }
            emit(new Event.CompositionUpdated(composition, change));
            return composition;
        } catch (RuntimeException failure) {
            emit(new Event.Failed(index.name() + ": " + message(failure)));
            throw failure;
        }
    }

    /** Refresh several indexes one after another; a failure of one does not stop the others. */
    public int refreshCompositions(List<String> indexIsins) {
        int failures = 0;
        for (int i = 0; i < indexIsins.size(); i++) {
            emit(new Event.Progress(indexIsins.get(i), i + 1, indexIsins.size()));
            try {
                refreshComposition(indexIsins.get(i));
            } catch (RuntimeException failure) {
                failures++;
            }
        }
        return failures;
    }

    private void emit(Event event) {
        for (Consumer<Event> listener : listeners) listener.accept(event);
    }

    private static String message(RuntimeException failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank()
                ? failure.getClass().getSimpleName() : failure.getMessage();
    }
}
