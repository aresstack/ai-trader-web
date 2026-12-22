package com.aresstack.aitrader.analysis.contribution;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;

import java.util.List;
import java.util.Optional;

/** Price series of one index member. Blocking; call from a worker thread. */
public interface MemberPricePort {
    /**
     * @param source   venue or provider of the prices, for the reader
     * @param adjusted true when splits and distributions are already taken out of the prices
     */
    record Prices(List<Candle> candles, String source, String currency, boolean adjusted) { }

    /**
     * @return empty when the source does not know the security
     * @throws RuntimeException when the source fails
     */
    Optional<Prices> prices(String isin, String name, HistoryRequest request);
}
