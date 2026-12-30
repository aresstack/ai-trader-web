package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import demo.ui.fx.dnd.InstrumentTransfer;
import javafx.scene.Node;

/** What the views of a watchlist tell their window: they show rows, the window knows what is done with them. */
interface WatchActions {
    /** One click: this is the value to look at. */
    void chosen(WatchRow row);

    /** Two clicks: its chart. */
    void opened(WatchRow row);

    /** A click on the hint of a row: the window it leads to. */
    void follow(WatchRow row, WatchHint hint);

    void menu(WatchRow row, Node at, double screenX, double screenY);

    /** Other rows are marked. */
    void marked();

    /** The marked rows shall leave the list. */
    void remove();

    void folded(WatchRow head, boolean folded);

    /** The user sorts by a column; null for no column any more. */
    void sorted(QuoteColumn column, boolean ascending);

    /** Something was dropped on the list. */
    void dropped(InstrumentTransfer instrument);

    void onScreen(WatchRow row);

    /** The mouse rests on a row; null when it has left. */
    void hovered(WatchRow row, Node at);
}
