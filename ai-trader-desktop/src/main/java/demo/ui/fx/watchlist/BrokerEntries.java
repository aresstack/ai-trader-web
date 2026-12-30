package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.watchlist.smart.EntryFinder;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.BrokerInstruments;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.workspace.DesktopContext;

import java.util.Optional;

/** Asks the broker for the name of a security and for the venue the user prefers for it. Blocking. */
final class BrokerEntries implements EntryFinder.Source {
    private final DesktopContext context;

    BrokerEntries(DesktopContext context) {
        this.context = context;
    }

    @Override public Optional<WatchlistEntry> find(InstrumentRef security) {
        return instrument(context.overview(), security).flatMap(this::entry);
    }

    /** What was dragged, found or clicked: on the venue it came with, else on the preferred one. */
    Optional<WatchlistEntry> find(InstrumentTransfer value) {
        if (value.listing() != null) return Optional.of(entry(value.instrument(), value.listing()));
        if (!value.resolved()) return context.overview().search(value.instrumentId()).stream().findFirst().flatMap(this::entry);
        Instrument known = value.instrument();
        // Some windows only know the number of a security; then the broker's own record leads to the venue.
        boolean numbered = !known.isin().isBlank() || !known.wkn().isBlank();
        try {
            Optional<WatchlistEntry> found = entry(known);
            if (found.isPresent() || !numbered) return found;
        } catch (RuntimeException unknown) {
            if (!numbered) throw unknown;
        }
        return find(new InstrumentRef("", known.wkn(), known.isin(), known.name()));
    }

    private Optional<WatchlistEntry> entry(Instrument instrument) {
        return context.listingPreference().choose(instrument, context.overview().listings(instrument)).map(listing -> entry(instrument, listing));
    }

    private WatchlistEntry entry(Instrument instrument, Listing listing) {
        return new WatchlistEntry(context.overview().commonName(instrument), listing, "", instrument.isin(), instrument.wkn());
    }

    private static Optional<Instrument> instrument(MarketOverview overview, InstrumentRef security) {
        Optional<Instrument> found = BrokerInstruments.byIsin(overview, security.isin());
        if (found.isEmpty() && !security.instrumentId().isEmpty()) found = overview.instrument(security.instrumentId());
        if (found.isPresent() || security.wkn().isEmpty()) return found;
        return overview.findInstruments(security.wkn()).instruments().stream().filter(hit -> security.wkn().equalsIgnoreCase(hit.wkn())).findFirst();
    }
}
