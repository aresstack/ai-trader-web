package com.aresstack.aitrader.application.news;

/**
 * Ticker symbol of an instrument at an external source.
 *
 * @param symbol  empty when no symbol is known
 * @param certain false when the symbol is only a guess, e.g. a broker display symbol
 * @param note    where the symbol comes from or why none is known
 */
public record SymbolMatch(String symbol, boolean certain, String note) {
    public SymbolMatch {
        symbol = symbol == null ? "" : symbol.strip().toUpperCase(java.util.Locale.ROOT);
        note = note == null ? "" : note;
    }

    public static SymbolMatch none(String note) {
        return new SymbolMatch("", false, note);
    }

    public boolean known() {
        return !symbol.isEmpty();
    }
}
