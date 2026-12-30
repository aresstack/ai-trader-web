package com.aresstack.aitrader.application.research.history;

import java.util.Optional;

/**
 * Daily bars with volume per security, shared by everything that looks at many securities at
 * once (screener, sector comparison, market map). Implementations keep what they read, so a
 * universe of several hundred members is read from the broker once and only topped up afterwards.
 *
 * <p>Blocking; call from a worker thread.
 */
public interface DailyHistory {
    /**
     * @param isin     the security
     * @param name     its name, for messages only
     * @param market   the market whose listing is wanted
     * @param sessions how many trading days back the caller needs
     * @return the series; empty when the source does not know the security. Without a connection
     *         the stored series is returned as it is, so callers check the date of its last bar.
     * @throws RuntimeException when the source fails
     */
    Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions);

    /**
     * What is kept already, whatever its age, without ever asking the source; empty when nothing
     * is. For everything that goes through hundreds of securities: it reads from disk each time and
     * leaves nothing behind in memory. May be called from several threads at once.
     * {@link HistoryKeeper} sees to it that there is something to read.
     */
    default Optional<DailySeries> stored(String isin, HomeMarket market) {
        return Optional.empty();
    }

    /** The same with its newest bars only, which is faster where ten years are stored and one or two are looked at. */
    default Optional<DailySeries> stored(String isin, HomeMarket market, int newest) {
        return stored(isin, market).map(series -> series.newest(newest));
    }
}
