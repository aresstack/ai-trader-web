package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.domain.Instrument;

/**
 * Finds the US ticker symbol for a broker instrument. The broker does not deliver one, so a symbol
 * is only known after it was assigned or entered; nothing is guessed from a short broker symbol.
 */
@FunctionalInterface
public interface SymbolLookup {
    SymbolMatch symbolOf(Instrument instrument);

    static SymbolLookup none() {
        return instrument -> SymbolMatch.none("Kein US-Symbol zugeordnet");
    }

    /** Ask this lookup first and the other one when it knows no symbol. */
    default SymbolLookup or(SymbolLookup other) {
        return instrument -> {
            SymbolMatch match = symbolOf(instrument);
            return match != null && match.known() ? match : other.symbolOf(instrument);
        };
    }
}
