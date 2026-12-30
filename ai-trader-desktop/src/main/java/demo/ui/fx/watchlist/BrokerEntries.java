package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.watchlist.smart.EntryFinder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.workspace.DesktopContext;

import java.util.Optional;

/** Asks the broker for the name of a security and for the venue the user prefers for it. Blocking. */
final class BrokerEntries implements EntryFinder.Source {
    private final DesktopContext context;

    BrokerEntries(DesktopContext context) {
        this.context = context;
    }

    @Override public Optional<WatchlistEntry> find(InstrumentRef security) {
        MarketOverview overview = context.overview();
        return instrument(overview, security).flatMap(instrument -> context.listingPreference().choose(instrument, overview.listings(instrument))
                .map(listing -> new WatchlistEntry(instrument.name(), listing, "", instrument.isin(), instrument.wkn())));
    }

    private static Optional<Instrument> instrument(MarketOverview overview, InstrumentRef security) {
        Optional<Instrument> found = BrokerInstruments.byIsin(overview, security.isin());
        if (found.isEmpty() && !security.instrumentId().isEmpty()) found = overview.instrument(security.instrumentId());
        if (found.isPresent() || security.wkn().isEmpty()) return found;
        return overview.findInstruments(security.wkn()).instruments().stream().filter(hit -> security.wkn().equalsIgnoreCase(hit.wkn())).findFirst();
    }
}
