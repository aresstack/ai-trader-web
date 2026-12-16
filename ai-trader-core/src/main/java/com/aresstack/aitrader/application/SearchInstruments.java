package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import java.util.List;
import java.util.Objects;

public final class SearchInstruments {
    private final InstrumentSearchPort instruments;

    public SearchInstruments(InstrumentSearchPort instruments) {
        this.instruments = Objects.requireNonNull(instruments, "instruments");
    }

    public List<Instrument> execute(String query) {
        return List.copyOf(instruments.search(query == null ? "" : query.strip()));
    }
}
