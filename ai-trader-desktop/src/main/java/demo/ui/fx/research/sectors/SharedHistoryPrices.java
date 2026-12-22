package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.sectors.IndexSectorSource;

import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Daily closes of index members from the history the research features share, so a universe of
 * several hundred members is read from the broker once for screener, sector comparison and map.
 * The shared history is looked up when needed; while it is missing, and for the index itself,
 * the direct way through the broker is used.
 */
final class SharedHistoryPrices implements IndexSectorSource.Prices {
    /** Sessions asked for: a month of returns needs 22 closes, the rest is room for holidays. */
    static final int SESSIONS = 30;
    private static final Set<String> US_UNIVERSES = Set.of("sp500", "sp100", "nasdaq100", "dowjones");

    private final Supplier<Optional<DailyHistory>> history;
    private final IndexSectorSource.Prices direct;

    SharedHistoryPrices(Supplier<Optional<DailyHistory>> history, IndexSectorSource.Prices direct) {
        this.history = history;
        this.direct = direct;
    }

    @Override public Optional<IndexSectorSource.Series> closes(String isin, String name) {
        return direct.closes(isin, name);
    }

    @Override public Optional<IndexSectorSource.Series> closes(String isin, String name, String universeId) {
        Optional<DailyHistory> shared;
        try {
            shared = history.get();
        } catch (RuntimeException | LinkageError unavailable) {
            shared = Optional.empty();
        }
        if (shared.isEmpty()) return direct.closes(isin, name, universeId);
        HomeMarket market = US_UNIVERSES.contains(universeId) ? HomeMarket.US : HomeMarket.GERMANY;
        return shared.get().series(isin, name, market, SESSIONS).map(SharedHistoryPrices::series);
    }

    static IndexSectorSource.Series series(DailySeries series) {
        return new IndexSectorSource.Series(series.symbol().isEmpty() ? null : series.symbol(), series.listing().currency(),
                series.recent(SESSIONS).stream().map(bar -> new IndexSectorSource.Close(bar.session(), bar.close())).toList());
    }
}
