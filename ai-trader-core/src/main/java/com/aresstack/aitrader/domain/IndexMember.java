package com.aresstack.aitrader.domain;

import java.util.Objects;

/**
 * One constituent of an index as observed on the provider's member page.
 *
 * @param notationId      provider quote id of the equity (Comdirect {@code ID_NOTATION}), may be null
 * @param notationIndexId provider id of the index the row belongs to ({@code ID_NOTATION_INDEX}), may be null
 * @param sourceUrl       equity detail page the row linked to
 */
public record IndexMember(String isin, String name, String notationId, String notationIndexId, String sourceUrl) {
    public IndexMember {
        Objects.requireNonNull(isin, "isin");
        name = name == null || name.isBlank() ? isin : name;
        sourceUrl = sourceUrl == null ? "" : sourceUrl;
    }
}
