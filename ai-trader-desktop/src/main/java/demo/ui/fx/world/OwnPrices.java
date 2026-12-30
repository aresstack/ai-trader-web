package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.StoredCasePrices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Daily prices for the user's own shares. The application collects the members of the large indexes by itself; a
 * share on the watchlist that is in none of them would have no price here, and one that is would wait its turn after
 * the first start. The shared history keeps what is read and only tops it up, so asking often costs little.
 */
final class OwnPrices {
    private final Supplier<Optional<DailyHistory>> history;
    private final Consumer<Set<String>> changed;

    /** @param changed told the ISINs of the shares with new prices */
    OwnPrices(Supplier<Optional<DailyHistory>> history, Consumer<Set<String>> changed) {
        this.history = history;
        this.changed = changed;
    }

    /**
     * Reads what is missing, one share after the other; call from a worker.
     *
     * @return whether there is anything new
     */
    boolean read(Collection<Company> shares) {
        DailyHistory shared = history.get().orElse(null);
        if (shared == null) return false;
        Set<String> found = new LinkedHashSet<>();
        for (Company share : shares) {
            var market = StoredCasePrices.market(share.market());
            try {
                Optional<DailySeries> before = shared.stored(share.isin(), market, 1);
                Optional<DailySeries> now = shared.series(share.isin(), share.name(), market, StoredCasePrices.SESSIONS);
                if (now.isPresent() && !same(before, now.get())) found.add(share.isin());
            } catch (RuntimeException unreachable) {
                // The connection is gone or busy; the next read goes on where this one stopped.
                break;
            }
        }
        if (!found.isEmpty()) changed.accept(found);
        return !found.isEmpty();
    }

    private static boolean same(Optional<DailySeries> before, DailySeries now) {
        return before.isPresent() && before.get().checkedAt().equals(now.checkedAt());
    }
}
