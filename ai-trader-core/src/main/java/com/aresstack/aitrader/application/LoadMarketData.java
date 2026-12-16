package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import java.util.Objects;

public final class LoadMarketData {
    private final MarketDataPort marketData;

    public LoadMarketData(MarketDataPort marketData) {
        this.marketData = Objects.requireNonNull(marketData, "marketData");
    }

    public MarketDataSnapshot execute(Listing listing) {
        return marketData.load(listing);
    }
}
