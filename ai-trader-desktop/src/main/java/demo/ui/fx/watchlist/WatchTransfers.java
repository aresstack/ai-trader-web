package demo.ui.fx.watchlist;

import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.dnd.InstrumentTransfer;

/** A watched value as an instrument on its venue: for a drag, a new chart or the windows linked to the list. */
final class WatchTransfers {
    private WatchTransfers() {
    }

    static InstrumentTransfer of(WatchRow row) {
        return of(row.entry());
    }

    /** The same for any row of a view; null for the head of a group. */
    static InstrumentTransfer any(WatchRow row) {
        return row.isHead() ? null : of(row);
    }

    static InstrumentTransfer of(WatchlistEntry entry) {
        return InstrumentTransfer.of(entry.instrumentName(), entry.listing(), entry.isin(), entry.wkn());
    }
}
