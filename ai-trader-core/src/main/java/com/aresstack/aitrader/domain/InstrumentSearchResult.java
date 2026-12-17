package com.aresstack.aitrader.domain;

import java.util.List;

/**
 * Reports resolved instruments together with hits the provider could not describe.
 *
 * @param instruments    resolved instruments in provider order
 * @param totalHits      number of identifiers returned by the provider search
 * @param unresolvedIds  identifiers whose details were unavailable
 * @param omittedHits    hits not resolved because the result limit was reached
 */
public record InstrumentSearchResult(List<Instrument> instruments, int totalHits,
                                     List<String> unresolvedIds, int omittedHits) {
    public InstrumentSearchResult {
        instruments = instruments == null ? List.of() : List.copyOf(instruments);
        unresolvedIds = unresolvedIds == null ? List.of() : List.copyOf(unresolvedIds);
        if (totalHits < instruments.size()) totalHits = instruments.size();
        if (omittedHits < 0) omittedHits = 0;
    }

    public static InstrumentSearchResult of(List<Instrument> instruments) {
        List<Instrument> values = instruments == null ? List.of() : instruments;
        return new InstrumentSearchResult(values, values.size(), List.of(), 0);
    }

    public boolean complete() {
        return unresolvedIds.isEmpty() && omittedHits == 0;
    }
}
