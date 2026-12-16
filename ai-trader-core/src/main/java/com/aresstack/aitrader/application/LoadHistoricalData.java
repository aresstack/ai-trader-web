package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import java.util.Objects;

public final class LoadHistoricalData {
    private final HistoricalDataPort history;

    public LoadHistoricalData(HistoricalDataPort history) {
        this.history = Objects.requireNonNull(history, "history");
    }

    public HistoricalDataSnapshot execute(Listing listing, HistoryRequest request) {
        return history.load(listing, request);
    }
}
