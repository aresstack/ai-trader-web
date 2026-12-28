package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.scene.control.MenuItem;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The watchlist star of an instrument window: empty while the window's instrument is not in the
 * watchlist, filled once it is. A click adds it or takes it out again.
 *
 * <p>The star speaks about the list every other "add to watchlist" uses, the first one, and about
 * the instrument rather than one venue: an instrument that is listed there with any venue counts
 * as contained, so switching the venue of a chart does not empty the star.
 */
final class WatchlistStar {
    static final String ON_CLASS = "watchlist-on";

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final IconButton button = new IconButton(Icons.STAR, "Zur Watchlist hinzufügen");
    private final Subscription subscription;
    private final Supplier<String> group;
    private Selection selection;

    /** @param group the selection group of the window as it is now; a window can be linked later */
    WatchlistStar(DesktopContext context, FxWorkspace workspace, String panelId, Supplier<String> group) {
        this.group = group;
        this.context = context;
        this.workspace = workspace;
        button.setId("instrument-star-" + panelId);
        button.getStyleClass().add("watchlist-star");
        button.setOnAction(event -> toggle());
        // Lists change on worker threads, also from the watchlist window itself.
        subscription = context.watchlists() == null ? () -> { }
                : context.watchlists().observe(lists -> Platform.runLater(this::refresh));
        refresh();
    }

    IconButton button() {
        return button;
    }

    void selectionChanged(Selection selected) {
        selection = selected;
        refresh();
    }

    /** Whether the window's instrument is in the watchlist. */
    boolean contained() {
        return selection != null && !entries(selection.instrument()).isEmpty();
    }

    /** The same action for a menu, worded for the current state. */
    MenuItem menuItem() {
        MenuItem item = new MenuItem(label());
        item.setDisable(!available());
        item.setOnAction(event -> toggle());
        return item;
    }

    void toggle() {
        if (!available()) return;
        Instrument instrument = selection.instrument();
        List<WatchlistEntry> present = entries(instrument);
        if (!present.isEmpty()) {
            String listId = target().map(Watchlist::id).orElse(null);
            for (WatchlistEntry entry : present) {
                workspace.execute(new WorkspaceCommand.RemoveFromWatchlist(listId, entry.listing().id().value()));
            }
            return;
        }
        // A chart that switched its venue itself does not tell its own window: ask the workspace.
        Listing known = workspace.selection(group.get())
                .filter(current -> current.instrument().id().equals(instrument.id()))
                .map(Selection::listing).orElse(selection.listing());
        if (known != null) {
            add(instrument, known);
            return;
        }
        // No venue chosen yet: take the preferred one, as the search does.
        context.worker().execute(() -> {
            try {
                Optional<Listing> chosen = context.listingPreference().choose(instrument, context.overview().listings(instrument));
                if (chosen.isEmpty()) workspace.reportFailure("Kein Handelsplatz für " + instrument.name() + ".");
                else add(instrument, chosen.get());
            } catch (RuntimeException failure) {
                workspace.reportFailure(failure.getMessage() == null ? "Handelsplätze nicht verfügbar." : failure.getMessage());
            }
        });
    }

    void close() {
        subscription.close();
    }

    private void add(Instrument instrument, Listing listing) {
        workspace.execute(new WorkspaceCommand.AddToWatchlist(null, instrument.name(), listing, instrument.isin(), instrument.wkn()));
    }

    private boolean available() {
        return selection != null && context.watchlists() != null;
    }

    private void refresh() {
        boolean on = contained();
        button.setDisable(!available());
        button.getStyleClass().remove(ON_CLASS);
        if (on) button.getStyleClass().add(ON_CLASS);
        button.setTooltipText(label());
    }

    private String label() {
        String list = target().map(Watchlist::name).orElse("Watchlist");
        return contained() ? "Aus „" + list + "“ entfernen" : "Zu „" + list + "“ hinzufügen";
    }

    private Optional<Watchlist> target() {
        if (context.watchlists() == null) return Optional.empty();
        List<Watchlist> lists = context.watchlists().all();
        return lists.isEmpty() ? Optional.empty() : Optional.of(lists.get(0));
    }

    private List<WatchlistEntry> entries(Instrument instrument) {
        return target().map(list -> list.entries().stream()
                .filter(entry -> entry.listing().instrumentId().equals(instrument.id())).toList()).orElse(List.of());
    }
}
