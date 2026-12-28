package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.world.LeadIndex;

import java.util.Optional;

/** Where the daily closes of the countries' indexes come from. Blocking; call from a worker thread. */
public interface WorldMarketSource {
    /**
     * @param sessions how many trading days back the globe needs
     * @return the closes; empty when the source does not know the index. A source without a connection returns
     *         what it kept, so callers look at the day of the last close.
     * @throws RuntimeException when the source fails
     */
    Optional<WorldMarkets.Series> closes(LeadIndex index, int sessions);
}
