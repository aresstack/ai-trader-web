package demo.ui.fx.watchlist;

import javafx.scene.Node;
import javafx.scene.Parent;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** One way to show the rows of a watchlist. Views come and go; rows, prices and the order belong to the window. */
interface WatchView {
    Parent node();

    /**
     * Show these rows in this order. Called whenever the list, its order or the filter has changed, also when nothing is
     * different in the end; marked rows stay marked as long as they are shown.
     */
    void show(List<WatchSection> sections);

    /** The marked rows, without heads. */
    List<WatchRow> marked();

    /**
     * Mark these rows without telling the window.
     *
     * @param intoView whether the first one has to be seen, wherever the view stands
     */
    void mark(Collection<WatchRow> rows, boolean intoView);

    /** Bring a row into view, as far as it is there and not folded away; which rows are marked stays as it is. */
    void see(WatchRow row);

    /** Where a row stands on screen, so that something can open below it; empty for one that is not there. */
    Optional<Node> place(WatchRow row);

    /** Begin with the first row, as another list does. */
    void toTop();

    /** Whether the arrow keys have come to the last row, or there is none. */
    boolean atEnd();

    /** Whether the small lines are on screen, so that their prices are needed. */
    boolean showsLines();
}
