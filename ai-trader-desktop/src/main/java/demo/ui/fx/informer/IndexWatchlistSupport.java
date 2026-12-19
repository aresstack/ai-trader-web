package demo.ui.fx.informer;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.IndexWatchlists;
import com.aresstack.aitrader.application.port.IndexMemberResolver;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.beans.value.ChangeListener;

import java.util.List;
import java.util.Optional;

/**
 * Desktop glue for index watchlists: the broker-backed member resolver and a follower that keeps
 * index watchlists in line with every newly collected member snapshot.
 */
public final class IndexWatchlistSupport {
    private IndexWatchlistSupport() {
    }

    /** Index watchlists over the context's index data; empty when the Informer collection is unavailable. */
    public static Optional<IndexWatchlists> service(DesktopContext context) {
        return context.indices() == null ? Optional.empty()
                : Optional.of(new IndexWatchlists(context.indices(), context.watchlists()));
    }

    /** Member to entry through the broker search and the configured listing preference. Blocking. */
    public static IndexMemberResolver resolver(DesktopContext context) {
        return member -> {
            List<Instrument> found = context.overview().findInstruments(member.isin()).instruments();
            Optional<Instrument> instrument = found.stream().filter(candidate -> candidate.isin().equalsIgnoreCase(member.isin()))
                    .findFirst().or(() -> found.stream().findFirst());
            if (instrument.isEmpty()) return Optional.empty();
            Optional<Listing> listing = context.listingPreference().choose(instrument.get(), context.overview().listings(instrument.get()));
            return listing.map(value -> new WatchlistEntry(instrument.get().name(), value, member.isin()));
        };
    }

    /**
     * Start following: a new snapshot updates the index's watchlist; on a fresh installation the
     * preset index watchlists are created once members are collected and the broker is connected.
     * Must be started on the FX thread; the work itself runs on the context's worker.
     */
    public static AutoCloseable follow(DesktopContext context) {
        Optional<IndexWatchlists> service = service(context);
        if (service.isEmpty()) return () -> { };
        IndexWatchlists lists = service.get();
        IndexMemberResolver resolver = resolver(context);
        Subscription events = context.indices().observe(event -> {
            if (event instanceof IndexDirectory.Event.CompositionUpdated updated && connected(context)) {
                context.worker().execute(() -> onComposition(lists, updated.composition(), resolver));
            }
        });
        ChangeListener<ConnectionController.State> connection = (observable, oldValue, state) -> {
            if (state == ConnectionController.State.CONNECTED) context.worker().execute(() -> catchUp(lists, context, resolver));
        };
        context.connection().stateProperty().addListener(connection);
        if (connected(context)) context.worker().execute(() -> catchUp(lists, context, resolver));
        return () -> {
            events.close();
            context.connection().stateProperty().removeListener(connection);
        };
    }

    private static void onComposition(IndexWatchlists lists, IndexComposition composition, IndexMemberResolver resolver) {
        try {
            if (lists.linked(composition.indexIsin()).isPresent()) lists.synchronize(composition.indexIsin(), resolver);
            else lists.provisionDefaults(resolver);
        } catch (RuntimeException ignored) {
            // The list keeps its last state; the user can update it from the watchlist menu.
        }
    }

    /** After connecting: provision a fresh installation and apply snapshots collected while offline. */
    private static void catchUp(IndexWatchlists lists, DesktopContext context, IndexMemberResolver resolver) {
        try {
            lists.provisionDefaults(resolver);
            for (Watchlist list : context.watchlists().all()) {
                list.index().ifPresent(link -> context.indices().composition(link.indexIsin())
                        .filter(latest -> latest.collectedAt().isAfter(link.compositionAt()))
                        .ifPresent(latest -> lists.synchronize(link.indexIsin(), resolver)));
            }
        } catch (RuntimeException ignored) {
            // Retried on the next connection or snapshot.
        }
    }

    private static boolean connected(DesktopContext context) {
        return context.connection().state() == ConnectionController.State.CONNECTED;
    }
}
