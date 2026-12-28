package com.aresstack.aitrader.domain.world;

import java.util.Objects;

/**
 * The stock index that stands for a country on the globe.
 *
 * @param countryCode ISO 3166 alpha-2 code of the country
 * @param name        the index as the user knows it, e.g. "DAX"
 * @param isin        the ISIN under which the broker lists the index
 * @param note        what to know when the index is only a stand-in, e.g. companies listed abroad; empty otherwise
 */
public record LeadIndex(String countryCode, String name, String isin, String note) {
    public LeadIndex {
        Objects.requireNonNull(countryCode, "countryCode");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(isin, "isin");
        note = note == null ? "" : note.strip();
    }
}
