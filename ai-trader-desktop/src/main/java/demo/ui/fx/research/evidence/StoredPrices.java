package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.evidence.PriceArchive;
import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.history.SessionTimes;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import demo.ui.fx.research.statistics.StoredDividends;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * The daily prices collected for the indexes, as the measurement wants them: every share once, at its first
 * home (New York before Xetra before the rest of the euro area), without the running day and with the
 * dividends the application happens to know. Reads what is stored and never asks a source.
 */
final class StoredPrices implements PriceArchive {
    private static final List<Situation.Market> HOMES = List.of(Situation.Market.US, Situation.Market.GERMANY, Situation.Market.EURO);
    /** The lists of members are read from files, and a collection reports every few hundred milliseconds. */
    private static final long LIST_AGE = TimeUnit.SECONDS.toNanos(30);

    private final ResearchServices services;
    private final StoredDividends dividends;
    private List<Listed> list;
    private long listedAt;

    /** @param companies stored company data with dividends; may be null */
    StoredPrices(ResearchServices services, SecurityInformation companies) {
        this.services = services;
        dividends = new StoredDividends(services, companies);
    }

    @Override public synchronized List<Listed> shares() {
        if (list != null && System.nanoTime() - listedAt < LIST_AGE) return list;
        IndexUniverses universes = services.find(IndexUniverses.class).orElse(null);
        if (universes == null) return List.of();
        Map<String, Listed> shares = new LinkedHashMap<>();
        for (Situation.Market home : HOMES) {
            for (IndexUniverses.Definition definition : universes.definitions()) {
                if (!definition.market().id().equals(home.id())) continue;
                universes.find(definition.code()).ifPresent(universe -> {
                    for (IndexMember member : universe.members()) {
                        if (!member.isin().isBlank()) shares.putIfAbsent(member.isin(), new Listed(member.isin(), member.name(), home));
                    }
                });
            }
        }
        list = List.copyOf(shares.values());
        listedAt = System.nanoTime();
        return list;
    }

    /** The members of an index may have changed. */
    synchronized void relist() {
        list = null;
    }

    @Override public Optional<PriceHistory> prices(Listed share) {
        return home(share.market()).flatMap(home -> services.find(DailyHistory.class).flatMap(history -> history.stored(share.isin(), home))
                .map(series -> history(series, share.name(), share.market(), home)));
    }

    /** The newest closes of a share that gave a signal, without the running day; empty when nothing is stored of it. */
    Optional<SignalCourse.Prices> recent(SignalDay signal, int bars) {
        return home(signal.market()).flatMap(home -> services.find(DailyHistory.class).flatMap(history -> history.stored(signal.isin(), home, bars))
                .flatMap(series -> SignalCourse.Prices.of(series, SessionTimes.lastFinalDay(home, series.checkedAt()))));
    }

    /** The home market with this id as the indexes define it. */
    Optional<HomeMarket> home(Situation.Market market) {
        return services.find(IndexUniverses.class).flatMap(universes -> universes.definitions().stream().map(IndexUniverses.Definition::market)
                .filter(home -> home.id().equals(market.id())).findFirst());
    }

    PriceHistory history(DailySeries series, String name, Situation.Market market, HomeMarket home) {
        // A bar read during trading hours is not the last word, even when the day is over by now.
        LocalDate unfinished = SessionTimes.lastFinalDay(home, series.checkedAt()).plusDays(1);
        return PriceHistory.of(series.isin(), name, market, series.bars(), unfinished, dividends.of(series.isin(), home.currency()));
    }
}
