package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * What the user changes about his lists. Every change starts from the stored list and is saved off the FX thread; the window
 * hears of the result like everybody else who shows a list. What is taken away goes through the workspace, which offers it back.
 */
final class WatchEdits {
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Supplier<Watchlist> shown;

    /** @param shown the list in the window; may give null */
    WatchEdits(DesktopContext context, FxWorkspace workspace, Supplier<Watchlist> shown) {
        this.context = context;
        this.workspace = workspace;
        this.shown = shown;
    }

    /** Something dropped on the list joins it, on the exchange it came with or else on the preferred one. */
    void add(InstrumentTransfer dropped) {
        Watchlist list = shown.get();
        if (list != null) Stars.of(context).add(workspace, list.id(), dropped, null, null);
    }

    /** Take entries to another list; they keep the day since which they are watched. */
    void move(List<ListingId> entries, String to) {
        Watchlist list = shown.get();
        if (list != null && !entries.isEmpty()) workspace.execute(new WorkspaceCommand.MoveWatchlistEntries(list.id(), to, entries.stream().map(ListingId::value).toList(), null));
    }

    /** Take entries off the list; the bar at the lower edge of the main window offers the way back. */
    void remove(Collection<WatchlistEntry> entries) {
        Watchlist list = shown.get();
        if (list == null) return;
        for (WatchlistEntry entry : entries) workspace.execute(new WorkspaceCommand.RemoveFromWatchlist(list.id(), entry.listing().id().value()));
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

    /** Delete the whole list; the way back is the same as for its entries. */
    void delete() {
        Watchlist list = shown.get();
        if (list != null) workspace.execute(new WorkspaceCommand.DeleteWatchlist(list.id()));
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
