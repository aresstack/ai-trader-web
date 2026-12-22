package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.sectors.IndexSectorSource;

import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import java.util.List;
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
    private static final Set<String> EURO_UNIVERSES = Set.of("eurostoxx50", "stoxx600");
    private static final java.util.Map<String, HomeMarket> MARKETS = new java.util.concurrent.ConcurrentHashMap<>();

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
        return shared.get().series(isin, name, homeMarket(universeId), SESSIONS).map(SharedHistoryPrices::series);
    }

    @Override public String market(String universeId) {
        return homeMarket(universeId).id();
    }

    /**
     * The market the screener uses for the same index, so both share one stored history per
     * security; for indexes the screener does not know, the US venues or the euro venues.
     */
    static HomeMarket homeMarket(String universeId) {
        return MARKETS.computeIfAbsent(universeId, id -> {
            String index = IndexSectorSource.defaults().stream().filter(definition -> definition.universe().id().equals(id))
                    .map(IndexSectorSource.Definition::members).findFirst().orElse("");
            List<IndexUniverses.Definition> screener = IndexUniverses.defaults();
            return screener.stream().filter(definition -> definition.index().equalsIgnoreCase(index)).map(IndexUniverses.Definition::market)
                    .findFirst().orElseGet(() -> US_UNIVERSES.contains(id) ? HomeMarket.US
                            : EURO_UNIVERSES.contains(id) ? screener.stream().map(IndexUniverses.Definition::market)
                                    .filter(market -> market.id().equals("eur")).findFirst().orElse(HomeMarket.GERMANY)
                            : HomeMarket.GERMANY);
        });
    }

    static IndexSectorSource.Series series(DailySeries series) {
        return new IndexSectorSource.Series(series.symbol().isEmpty() ? null : series.symbol(), series.listing().currency(),
                series.recent(SESSIONS).stream().map(bar -> new IndexSectorSource.Close(bar.session(), bar.close())).toList());
    }
}
