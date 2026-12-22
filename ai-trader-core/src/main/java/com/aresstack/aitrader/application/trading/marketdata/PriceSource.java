package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;

import java.util.List;

/**
 * One way to learn the price of an underlying. A source answers with every candidate it has,
 * including unavailable ones with their reason, and never throws for missing data. Other parts of
 * the application add their own sources, e.g. a screener with delayed values as
 * {@link com.aresstack.aitrader.domain.trading.marketdata.PriceKind#THIRD_PARTY}.
 */
public interface PriceSource {
    /** Stable key, e.g. {@code venues}. */
    String id();

    /** May block; called on a worker. */
    List<PriceCandidate> candidates(UnderlyingRequest request);
}
