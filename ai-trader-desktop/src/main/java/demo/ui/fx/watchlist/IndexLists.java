package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.IndexWatchlists;
import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.informer.IndexWatchlistSupport;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/** The lists that follow an index: their entries in the menu, their update, and which index a value belongs to. */
final class IndexLists {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final DesktopContext context;
    private final Consumer<String> say;
    private final Consumer<String> show;
    private Map<String, List<String>> memberships = Map.of();
    private volatile boolean closed;

    /**
     * @param say  tells the user how far an update is
     * @param show brings the list with this id into the window
     */
    IndexLists(DesktopContext context, Consumer<String> say, Consumer<String> show) {
        this.context = context;
        this.say = say;
        this.show = show;
    }

    /** The entries of the menu; they are read from the store, so they arrive a moment later on the FX thread. */
    void entries(Watchlist shown, Consumer<List<MenuItem>> ready) {
        Optional<IndexWatchlists> service = IndexWatchlistSupport.service(context);
        context.worker().execute(() -> {
            List<IndexWatchlists.PresetState> states;
            try {
                states = service.map(IndexWatchlists::states).orElse(List.of());
            } catch (RuntimeException failure) {
                states = List.of();
            }
            List<IndexWatchlists.PresetState> loaded = states;
            Platform.runLater(() -> {
                if (!closed) ready.accept(service.map(found -> items(found, loaded, shown)).orElse(List.of()));
            });
        });
    }

    private List<MenuItem> items(IndexWatchlists service, List<IndexWatchlists.PresetState> states, Watchlist shown) {
        Menu presets = new Menu("Index-Watchlist hinzufügen");
        for (IndexWatchlists.PresetState state : states) {
            MenuItem item = new MenuItem(label(state));
            item.setOnAction(event -> synchronize(service, state.preset().name(),
                    target -> target.refreshAndSynchronize(state.preset(), IndexWatchlistSupport.resolver(context))));
            presets.getItems().add(item);
        }
        MenuItem update = new MenuItem("Index-Watchlist aktualisieren");
        Optional<IndexWatchlistLink> link = Optional.ofNullable(shown).flatMap(Watchlist::index);
        update.setDisable(link.isEmpty());
        link.ifPresent(value -> update.setOnAction(event -> synchronize(service, value.indexName(),
                target -> target.refreshAndSynchronize(value.indexIsin(), IndexWatchlistSupport.resolver(context)))));
        return List.of(presets, update);
    }

    private static String label(IndexWatchlists.PresetState state) {
        String text = state.preset().name();
        if (state.watchlist().isPresent()) text += " · vorhanden, abgleichen";
        return text + state.composition().map(composition -> " · Mitglieder vom " + STAMP.format(composition.collectedAt()))
                .orElse(" · Mitglieder werden erfasst");
    }

    /** Collect the members from the Informer, then create or align the index watchlist; needs the broker. */
    private void synchronize(IndexWatchlists service, String name, Function<IndexWatchlists, IndexWatchlists.SyncResult> action) {
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            say.accept(Offline.after("Index-Watchlists"));
            return;
        }
        say.accept(name + ": Mitglieder werden erfasst und abgeglichen …");
        context.worker().execute(() -> {
            String message;
            String id = null;
            try {
                IndexWatchlists.SyncResult result = action.apply(service);
                message = result.summary();
                id = result.watchlist().id();
            } catch (RuntimeException failure) {
                message = name + ": " + (failure.getMessage() == null ? "Abgleich fehlgeschlagen." : failure.getMessage());
            }
            String text = message;
            String found = id;
            Platform.runLater(() -> {
                if (closed) return;
                if (found != null) show.accept(found);
                say.accept(text);
            });
        });
    }

    /** Which list mirrors which index, and how old its members are; null for a list of the user. */
    static String origin(Watchlist list) {
        return list.index().map(link -> "Mitglieder des " + link.indexName() + ", Stand " + STAMP.format(link.compositionAt())).orElse(null);
    }

    // ── Which index a value belongs to ─────────────────────────

    void readMemberships() {
        Optional<IndexWatchlists> service = IndexWatchlistSupport.service(context);
        if (service.isEmpty()) return;
        context.worker().execute(() -> {
            Map<String, List<String>> read;
            try {
                read = service.get().memberships();
            } catch (RuntimeException failure) {
                return;
            }
            Platform.runLater(() -> memberships = read);
        });
    }

    List<String> memberships(WatchlistEntry entry) {
        return memberships.getOrDefault(entry.isin().toUpperCase(Locale.ROOT), List.of());
    }

    void close() {
        closed = true;
    }
}
