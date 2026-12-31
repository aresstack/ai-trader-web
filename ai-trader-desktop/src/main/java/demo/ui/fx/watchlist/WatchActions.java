package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import demo.ui.fx.dnd.InstrumentLoad;
import javafx.scene.Node;

import java.util.Optional;

/** What the views of a watchlist tell their window: they show rows, the window knows what is done with them. */
interface WatchActions {
    /** A click on the hint of a row: the window it leads to. */
    void follow(WatchRow row, WatchHint hint);

    void menu(WatchRow row, Node at, double screenX, double screenY);

    /** Other rows are marked. */
    void marked();

    /** A click on the star of a row; the right mouse button always asks for all lists. */
    void starred(WatchRow row, Node star, boolean everyList);

    /**
     * The user wants to write something down about a value.
     *
     * @param at    where he has clicked; the slip opens below it
     * @param price whether he has clicked on the price he waits for, not on the note
     */
    void note(WatchRow row, Node at, boolean price);

    /** A click on the bell beside a wish price. */
    void alarm(WatchRow row);

    /** Whether there are alarms at all, so that a wish price has a bell. */
    boolean alarming();

    /** The marked rows shall leave the list. */
    void remove();

    /** The mouse takes this row along, and with it all marked ones if it is one of them; nothing for the head of a group. */
    Optional<InstrumentLoad> taken(WatchRow row);

    void folded(WatchRow head, boolean folded);

    /** The user sorts by a column; null for no column any more. */
    void sorted(QuoteColumn column, boolean ascending);

    void onScreen(WatchRow row);

    /** The mouse rests on a row; null when it has left. */
    void hovered(WatchRow row, Node at);
}
