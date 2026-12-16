package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;

public interface HistoricalDataPort {
    HistoricalDataSnapshot load(Listing listing, HistoryRequest request);
}
