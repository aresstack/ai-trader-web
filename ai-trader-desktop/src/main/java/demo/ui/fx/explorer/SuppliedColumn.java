package demo.ui.fx.explorer;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.domain.WatchlistEntry;
import javafx.scene.control.IndexedCell;

import java.util.List;
import java.util.stream.Stream;

/**
 * A column of the watchlist whose content neither the entry nor its price holds, e.g. the next price alarm. A feature
 * offers it once at the start of the application; without an offer the column does not exist for the user.
 */
public interface SuppliedColumn {
    /** One of the columns that are {@link QuoteColumn#supplied()}. */
    QuoteColumn column();

    /** What the column sorts by, or null for nothing; asked on the FX thread, so it has to be at hand. */
    Object value(WatchlistEntry entry);

    /** Puts the value into the cell, as a text or a node; null for an entry without one. */
    void show(IndexedCell<?> cell, WatchlistEntry entry, Object value);

    /** Told, on any thread, when values have changed. */
    Subscription onChange(Runnable changed);

    /** The columns features have offered, kept among the services of their program so that they end with it. */
    record Offers(List<SuppliedColumn> columns) { }

    static void offer(ResearchServices services, SuppliedColumn column) {
        services.provide(Offers.class, new Offers(Stream.concat(all(services).stream(), Stream.of(column)).toList()));
    }

    static List<SuppliedColumn> all(ResearchServices services) {
        return services.find(Offers.class).map(Offers::columns).orElse(List.of());
    }
}
