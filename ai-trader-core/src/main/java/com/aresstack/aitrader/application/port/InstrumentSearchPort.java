package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import java.util.List;

public interface InstrumentSearchPort {
    List<Instrument> search(String query);

    /** Search and report hits whose details could not be resolved. */
    default InstrumentSearchResult find(String query) {
        return InstrumentSearchResult.of(search(query));
    }
}
