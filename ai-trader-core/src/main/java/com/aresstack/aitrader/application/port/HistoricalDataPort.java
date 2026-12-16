package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;

public interface HistoricalDataPort {
    HistoricalDataSnapshot load(Listing listing, HistoryRequest request);

    default Subscription subscribe(Listing listing, HistoryRequest request,
                                   java.util.function.Consumer<HistoricalDataSnapshot> onSnapshot,
                                   java.util.function.Consumer<Throwable> onError) {
        throw new UnsupportedOperationException("Historical updates are not available.");
    }
}
