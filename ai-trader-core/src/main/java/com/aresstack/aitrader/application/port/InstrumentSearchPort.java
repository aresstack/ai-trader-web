package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import java.util.List;
import java.util.Optional;

public interface InstrumentSearchPort {
    List<Instrument> search(String query);

    /** Search and report hits whose details could not be resolved. */
    default InstrumentSearchResult find(String query) {
        return InstrumentSearchResult.of(search(query));
    }

    /** Details of one instrument by its provider id, e.g. for a depot position; empty when unknown. */
    default Optional<Instrument> resolve(String instrumentId) {
        return Optional.empty();
    }

    /** The name people know an instrument by, where the provider calls it differently: "GERMANY DAX(TR)" is the DAX. */
    default Optional<String> commonName(Instrument instrument) {
        return Optional.empty();
    }
}
