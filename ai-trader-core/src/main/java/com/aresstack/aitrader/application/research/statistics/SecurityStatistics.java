package com.aresstack.aitrader.application.research.statistics;

import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.statistics.IndustryCourse;
import com.aresstack.aitrader.domain.statistics.MarketBeta;
import com.aresstack.aitrader.domain.statistics.SpanRisk;
import com.aresstack.aitrader.domain.statistics.VolatilityPoint;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;

import java.util.List;
import java.util.Optional;

/**
 * Figures about one security that several windows need and that have to be the same in all of them. They rest on the
 * finished trading days the application has stored already, with share splits and known dividends worked in, and are kept
 * for a while, so a list may ask for all of its rows.
 *
 * <p>No answer ever asks the broker for a security. Whoever looks at a single one that belongs to no index and no
 * watchlist reads its days first: {@code DailyHistory.series(isin, name, market, HistoryKeeper.FIRST_SESSIONS)}.
 *
 * <p>Reads from disk, so call it from a worker thread. Safe for several threads.
 */
public interface SecurityStatistics {
    /** The home market whose stored days are used when the caller names none; empty when nothing is stored. */
    Optional<HomeMarket> home(String isin);

    /** How much the price fluctuates and how that compares with the last twelve months; empty with less than a month of days. */
    Optional<VolatilityProfile> volatility(String isin, HomeMarket market);

    /**
     * How the fluctuation of a month stood on every trading day of the last twelve months, the oldest first; its last
     * value is {@link VolatilityProfile#recent()}. Empty with less than a month of days.
     */
    default List<VolatilityPoint> volatilityCourse(String isin, HomeMarket market) {
        return List.of();
    }

    /** How strongly a share follows the main index of its market; empty with less than three months of common days. */
    Optional<MarketBeta> beta(String isin, HomeMarket market);

    /** The course of the companies of the same industry at the same market; empty with fewer than three of them. */
    Optional<IndustryCourse> industry(String isin, HomeMarket market);

    /**
     * Fluctuation and beta over a week, a month, a quarter, one, three and five years, as far as the stored days reach;
     * the shortest span first. May read five years of the market's index from the broker once.
     */
    default List<SpanRisk> risks(String isin, HomeMarket market) {
        return List.of();
    }

    default Optional<VolatilityProfile> volatility(String isin) {
        return home(isin).flatMap(market -> volatility(isin, market));
    }

    default Optional<MarketBeta> beta(String isin) {
        return home(isin).flatMap(market -> beta(isin, market));
    }

    default Optional<IndustryCourse> industry(String isin) {
        return home(isin).flatMap(market -> industry(isin, market));
    }

    /** Knows nothing. */
    static SecurityStatistics none() {
        return new SecurityStatistics() {
            @Override public Optional<HomeMarket> home(String isin) {
                return Optional.empty();
            }

            @Override public Optional<VolatilityProfile> volatility(String isin, HomeMarket market) {
                return Optional.empty();
            }

            @Override public Optional<MarketBeta> beta(String isin, HomeMarket market) {
                return Optional.empty();
            }

            @Override public Optional<IndustryCourse> industry(String isin, HomeMarket market) {
                return Optional.empty();
            }
        };
    }
}
