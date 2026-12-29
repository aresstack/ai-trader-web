package demo.ui.fx.world;

import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.world.WorldMarketSource;
import com.aresstack.aitrader.application.world.WorldMarkets;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The indexes' closes from the daily history the research features share. It keeps what it read on disk, so the
 * globe is coloured right after the start, before the broker is connected, and only the newest days are read
 * again afterwards. The advisors' world tools read the same closes.
 */
public final class HistoryWorldMarkets implements WorldMarketSource {
    /**
     * An index has no home venue to prefer; the listing the application prefers anyway is read. The id is the
     * folder the series are kept in.
     */
    static final HomeMarket INDEXES = new HomeMarket("index", "Leitindizes", "", List.of(), List.of(), ZoneId.of("Europe/Berlin"));

    private final Supplier<Optional<DailyHistory>> history;

    public HistoryWorldMarkets(Supplier<Optional<DailyHistory>> history) {
        this.history = history;
    }

    @Override public Optional<WorldMarkets.Series> closes(LeadIndex index, int sessions) {
        DailyHistory shared = history.get().orElseThrow(() -> new IllegalStateException("Kurshistorie steht nicht bereit"));
        return shared.series(index.isin(), index.name(), INDEXES, sessions).map(series -> new WorldMarkets.Series(index,
                series.listing().currency(),
                series.bars().stream().map(bar -> new WorldMarkets.DayClose(bar.session(), bar.close())).toList()));
    }
}
