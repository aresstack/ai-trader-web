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

    static InstrumentTransfer of(WatchlistEntry entry) {
        return InstrumentTransfer.of(entry.instrumentName(), entry.listing(), entry.isin(), entry.wkn());
    }
}
