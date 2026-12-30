package demo.ui.fx.explorer;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.workspace.DesktopContext;
import javafx.scene.control.IndexedCell;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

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

    List<Function<DesktopContext, SuppliedColumn>> OFFERS = new CopyOnWriteArrayList<>();

    /** @param offer makes the column for a window, or gives null where it is not available */
    static void offer(Function<DesktopContext, SuppliedColumn> offer) {
        OFFERS.add(offer);
    }

    static List<SuppliedColumn> all(DesktopContext context) {
        return OFFERS.stream().map(offer -> offer.apply(context)).filter(Objects::nonNull).toList();
    }
}
