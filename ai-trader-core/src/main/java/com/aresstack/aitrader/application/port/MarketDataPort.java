package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

public interface MarketDataPort {
    MarketDataSnapshot load(Listing listing);

    default Subscription subscribe(Listing listing,
                                   java.util.function.Consumer<MarketDataSnapshot> onSnapshot,
                                   java.util.function.Consumer<Throwable> onError) {
        throw new UnsupportedOperationException("Market data updates are not available.");
    }
}
