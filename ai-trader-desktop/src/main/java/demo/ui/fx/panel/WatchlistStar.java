package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.watchlist.StarButton;
import demo.ui.fx.watchlist.Stars;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.control.MenuItem;

import java.util.function.Supplier;

/**
 * The watchlist star of an instrument window: in its title, and as an entry of its menus. It speaks about the instrument rather
 * than one venue: listed with any venue it counts as contained, so switching the venue of a chart does not empty the star.
 */
final class WatchlistStar {
    private final FxWorkspace workspace;
    private final Stars stars;
    private final StarButton button;
    private final Supplier<String> group;
    private Selection selection;

    /** @param group the selection group of the window as it is now; a window can be linked later */
    WatchlistStar(DesktopContext context, FxWorkspace workspace, String panelId, Supplier<String> group) {
        this.group = group;
        this.workspace = workspace;
        stars = Stars.of(context);
        button = new StarButton(context, workspace, this::shown);
        button.setId("instrument-star-" + panelId);
    }

    StarButton button() {
        return button;
    }

    void selectionChanged(Selection selected) {
        selection = selected;
        button.refresh();
    }

    /** The same for a menu: one entry, or the lists with their ticks. */
    MenuItem menuItem() {
        InstrumentTransfer value = shown();
        if (value != null) return stars.entry(workspace, value);
        MenuItem nothing = new MenuItem("Zur Watchlist hinzufügen");
        nothing.setDisable(true);
        return nothing;
    }

    void close() {
        button.close();
    }

    /** The instrument of the window with the venue it shows; without one yet the preferred venue is taken, as the search does. */
    private InstrumentTransfer shown() {
        if (selection == null) return null;
        // A chart that switched its venue itself does not tell its own window: ask the workspace.
        Listing venue = workspace.selection(group.get()).filter(current -> current.instrument().id().equals(selection.instrument().id()))
                .map(Selection::listing).orElse(selection.listing());
        return InstrumentTransfer.of(selection.instrument(), venue);
    }
}
