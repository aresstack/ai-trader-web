package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

public interface MarketDataPort {
    MarketDataSnapshot load(Listing listing);
}
