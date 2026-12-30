package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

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

    /** The short sign people know an instrument by, such as DAX or Nikkei; empty when there is none that means it alone. */
    default Optional<String> commonSign(Instrument instrument) {
        return Optional.empty();
    }

    /** Whether the text leaves no doubt that this instrument is meant, so that nobody has to choose it from a list. */
    default boolean means(String text, Instrument instrument) {
        return !text.isBlank() && Stream.of(instrument.id(), instrument.isin(), instrument.wkn(), instrument.symbol())
                .anyMatch(text.strip()::equalsIgnoreCase);
    }
}
