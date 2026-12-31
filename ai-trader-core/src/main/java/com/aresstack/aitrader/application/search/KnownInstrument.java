package com.aresstack.aitrader.application.search;

import java.util.List;
import java.util.Objects;

/**
 * An instrument the application knows by name without asking the provider.
 *
 * @param isin   identifies it at the provider
 * @param kind   what it is, as shown to the user: "Index", "Aktie", "Fonds", "Rohstoff", "Währung" or "Future"
 * @param rank   how well known it is, 1 to 100
 * @param name   the name people know it by
 * @param others short names, tickers and former names
 */
public record KnownInstrument(String isin, String kind, int rank, String name, List<String> others) {
    /** From here on nearly everybody means this instrument, and not another one of a similar name. */
    static final int WELL_KNOWN = 50;
    /** Below, the name comes from index data full of abbreviations and is no better than the provider's. */
    static final int WELL_NAMED = 40;

    public KnownInstrument {
        Objects.requireNonNull(isin, "isin");
        Objects.requireNonNull(name, "name");
        kind = kind == null ? "" : kind;
        others = others == null ? List.of() : List.copyOf(others);
    }

    boolean wellKnown() {
        return rank >= WELL_KNOWN;
    }

    boolean wellNamed() {
        return rank >= WELL_NAMED;
    }

    boolean isIndex() {
        return kind.equals("Index");
    }

    boolean isShare() {
        return kind.equals("Aktie");
    }

    /** The German securities number, where the ISIN contains it; empty otherwise. */
    public String wkn() {
        boolean contained = isin.startsWith("DE000") || isin.startsWith("EU000") || isin.startsWith("XC000");
        return contained && isin.length() == 12 ? isin.substring(5, 11) : "";
    }
}
