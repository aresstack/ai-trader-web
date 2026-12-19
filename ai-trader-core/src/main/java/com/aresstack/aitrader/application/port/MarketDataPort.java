package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;

public interface MarketDataPort {
    MarketDataSnapshot load(Listing listing);

    default Subscription subscribe(Listing listing,
                                   java.util.function.Consumer<MarketDataSnapshot> onSnapshot,
                                   java.util.function.Consumer<Throwable> onError) {
        throw new UnsupportedOperationException("Market data updates are not available.");
    }

    /**
     * Subscribe to the market order book (level 2) of a listing. The first update is a snapshot or
     * {@link MarketDepthUpdate.NotProvided}; level 1 quotes must never be reported as depth.
     *
     * @param levels requested lines per side; a provider may deliver fewer
     */
    default Subscription subscribeDepth(Listing listing, int levels,
                                        java.util.function.Consumer<MarketDepthUpdate> onUpdate,
                                        java.util.function.Consumer<Throwable> onError) {
        throw new UnsupportedOperationException("Market depth is not available.");
    }
}
