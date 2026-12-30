package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * What the user changes about his lists. Every change starts from the stored list and is saved off the FX thread; the window
 * hears of the result like everybody else who shows a list. What is taken away can be taken back.
 */
final class WatchEdits {
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Supplier<Watchlist> shown;
    private final BiConsumer<String, Runnable> notice;

    /**
     * @param shown  the list in the window; may give null
     * @param notice says what has happened and takes it back when asked
     */
    WatchEdits(DesktopContext context, FxWorkspace workspace, Supplier<Watchlist> shown, BiConsumer<String, Runnable> notice) {
        this.context = context;
        this.workspace = workspace;
        this.shown = shown;
        this.notice = notice;
    }

    /** Something dropped on the list joins it, on the exchange it came with or else on the preferred one. */
    void add(InstrumentTransfer dropped) {
        Watchlist list = shown.get();
        if (list == null) return;
        context.worker().execute(() -> {
            try {
                Optional<Instrument> instrument = dropped.resolved() ? Optional.of(dropped.instrument())
                        : context.overview().search(dropped.instrumentId()).stream().findFirst();
                Optional<Listing> listing = dropped.listing() != null ? Optional.of(dropped.listing()) : instrument
                        .flatMap(value -> context.listingPreference().choose(value, context.overview().listings(value)));
                if (listing.isEmpty()) {
                    workspace.reportFailure("Für „" + dropped.label() + "“ gibt es beim Broker keinen Handelsplatz.");
                    return;
                }
                Instrument value = instrument.orElseThrow();
                Platform.runLater(() -> workspace.execute(new WorkspaceCommand.AddToWatchlist(list.id(), value.name(), listing.get(),
                        value.isin(), value.wkn())));
            } catch (RuntimeException failure) {
                workspace.reportFailure("„" + dropped.label() + "“ konnte nicht hinzugefügt werden: " + InstrumentText.failure(failure));
            }
        });
    }

    void remove(Collection<WatchlistEntry> entries) {
        Watchlist list = shown.get();
        if (list == null || entries.isEmpty()) return;
        List<ListingId> ids = entries.stream().map(entry -> entry.listing().id()).toList();
        // Their places, so that they come back where they were.
        List<WatchlistEntry> before = list.entries();
        update(list.id(), current -> {
            List<WatchlistEntry> rest = new ArrayList<>(current.entries());
            rest.removeIf(entry -> ids.contains(entry.listing().id()));
            return current.withEntries(rest);
        });
        String what = entries.size() == 1 ? entries.iterator().next().instrumentName() : entries.size() + " Werte";
        notice.accept(what + " entfernt", () -> update(list.id(), current -> back(current, before, ids)));
    }

    /** The removed entries at their old places among those that are still there. */
    static Watchlist back(Watchlist current, List<WatchlistEntry> before, List<ListingId> removed) {
        List<WatchlistEntry> entries = new ArrayList<>(current.entries());
        for (int i = 0; i < before.size(); i++) {
            WatchlistEntry entry = before.get(i);
            ListingId id = entry.listing().id();
            if (!removed.contains(id) || entries.stream().anyMatch(other -> other.listing().id().equals(id))) continue;
            // Behind the nearest neighbour above it that is still on the list.
            int place = 0;
            for (int k = i - 1; k >= 0 && place == 0; k--) {
                ListingId above = before.get(k).listing().id();
                for (int n = 0; n < entries.size(); n++) if (entries.get(n).listing().id().equals(above)) place = n + 1;
            }
            entries.add(place, entry);
        }
        return current.withEntries(entries);
    }

    void change(UnaryOperator<Watchlist> update) {
        Watchlist list = shown.get();
        if (list != null) update(list.id(), update);
    }

    private void update(String id, UnaryOperator<Watchlist> update) {
        run(() -> context.watchlists().update(id, update));
    }

    /** @param created told the id of the new list on the FX thread */
    void create(String name, Consumer<String> created) {
        run(() -> {
            String id = context.watchlists().create(name).id();
            Platform.runLater(() -> created.accept(id));
        });
    }

    void rename(String name) {
        change(list -> list.rename(name));
    }

    /** @param back told the id of the list on the FX thread when it has been brought back */
    void delete(Consumer<String> back) {
        Watchlist list = shown.get();
        if (list == null) return;
        run(() -> {
            int place = context.watchlists().all().stream().map(Watchlist::id).toList().indexOf(list.id());
            Watchlist stored = context.watchlists().find(list.id()).orElse(list);
            context.watchlists().delete(list.id());
            Platform.runLater(() -> notice.accept("„" + list.name() + "“ gelöscht", () -> run(() -> {
                context.watchlists().insert(stored, Math.max(0, place));
                Platform.runLater(() -> back.accept(stored.id()));
            })));
        });
    }

    private void run(Runnable change) {
        context.worker().execute(() -> {
            try {
                change.run();
            } catch (RuntimeException failure) {
                workspace.reportFailure(failure.getMessage() == null ? "Watchlist nicht geändert." : failure.getMessage());
            }
        });
    }
}
