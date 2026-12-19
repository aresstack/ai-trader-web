package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.MarketIndex;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * A preconfigured index for the market overview. Only the identity of the index is built in;
 * its members always come from the collected catalog data, never from a compiled-in list.
 *
 * @param name display name, also the fallback key when the catalog lacks the ISIN
 * @param isin index ISIN, the preferred key into the catalog
 */
public record IndexPreset(String name, String isin) {
    /** The German benchmark family in the order the market overview shows it. */
    public static final List<IndexPreset> GERMAN_BENCHMARKS = List.of(
            new IndexPreset("DAX", "DE0008469008"),
            new IndexPreset("MDAX", "DE0008467416"),
            new IndexPreset("SDAX", "DE0009653386"),
            new IndexPreset("TecDAX", "DE0007203275"));

    public IndexPreset {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(isin, "isin");
    }

    /** The catalog's entry for this index: by ISIN, else by exact name; empty when not collected. */
    public Optional<MarketIndex> resolve(IndexCatalog catalog) {
        Optional<MarketIndex> byIsin = catalog.byIsin(isin);
        if (byIsin.isPresent()) return byIsin;
        String wanted = normalized(name);
        return catalog.indexes().stream().filter(index -> normalized(index.name()).equals(wanted)).findFirst();
    }

    private static String normalized(String text) {
        String value = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        // Providers often append the asset class, e.g. "DAX Index" or "MDAX®".
        value = value.replace("®", "").replaceAll("\\s+(performance-?)?index$", "");
        return value.strip();
    }
}
