package com.aresstack.aitrader.domain.research.etf;

import java.util.List;

/**
 * A stored search: the index to find, the texts to ask the sources for and the demands on the
 * share class. Profiles are data; the first one, "MSCI World", is only the default.
 *
 * @param id             stable id, e.g. {@code msci-world}
 * @param indexFamily    id of the wanted index family, see {@link EtfIndexIdentity#family()}; empty accepts any index
 * @param indexModifiers additions the wanted index carries, e.g. {@code ex USA}; empty for the plain index
 * @param searchTerms    texts for the name search of a source, most specific first
 * @param screenerQuery  filter string for an external screener in that screener's own syntax; empty when none is set
 */
public record EtfProfile(String id, String name, String indexFamily, List<String> indexModifiers,
                         List<String> searchTerms, String screenerQuery, EtfFilter filter) {
    public EtfProfile {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("A profile needs an id.");
        name = name == null || name.isBlank() ? id : name.strip();
        indexFamily = indexFamily == null ? "" : indexFamily;
        indexModifiers = indexModifiers == null ? List.of() : List.copyOf(indexModifiers);
        searchTerms = searchTerms == null ? List.of() : searchTerms.stream().filter(term -> term != null && !term.isBlank()).map(String::strip).toList();
        screenerQuery = screenerQuery == null ? "" : screenerQuery.strip();
        filter = filter == null ? EtfFilter.any() : filter;
    }

    /** The first profile: the plain MSCI World as a UCITS fund, any share class. */
    public static EtfProfile msciWorld() {
        return new EtfProfile("msci-world", "MSCI World", "MSCI_WORLD", List.of(), List.of("MSCI World"), "",
                EtfFilter.any().withUcits(EtfProduct.Ucits.YES));
    }

    /** A one-off search for a text the user typed: every ETF the sources find, no index demand. */
    public static EtfProfile adHoc(String text) {
        return new EtfProfile("ad-hoc", "Direkte Suche", "", List.of(), List.of(text == null ? "" : text), "", EtfFilter.any());
    }

    public EtfProfile withFilter(EtfFilter value) {
        return new EtfProfile(id, name, indexFamily, indexModifiers, searchTerms, screenerQuery, value);
    }

    @Override public String toString() {
        return name;
    }
}
