package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.many.ManyValues;
import com.aresstack.aitrader.application.watchlist.many.ValueLookup;
import com.aresstack.aitrader.application.watchlist.many.WrittenValue;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.workspace.DesktopContext;

import java.util.List;
import java.util.Optional;

/** Asks for pasted values what the search of the program finds, and on which venue the user watches it. Blocking. */
final class BrokerValues implements ManyValues.Broker {
    private final ValueLookup lookup;
    private final BrokerEntries entries;

    BrokerValues(DesktopContext context) {
        entries = new BrokerEntries(context);
        lookup = new ValueLookup(new ValueLookup.Search() {
            @Override public List<Instrument> find(String text) {
                return context.overview().findInstruments(text).instruments();
            }

            @Override public boolean means(String text, Instrument instrument) {
                return context.overview().means(text, instrument);
            }

            @Override public String name(Instrument instrument) {
                return context.overview().commonName(instrument);
            }
        });
    }

    @Override public ValueLookup.Answer find(WrittenValue value) {
        return lookup.find(value);
    }

    @Override public Optional<WatchlistEntry> entry(Instrument instrument) {
        return entries.find(InstrumentTransfer.of(instrument));
    }
}
