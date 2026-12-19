package com.aresstack.aitrader.domain.finder;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One row of a finder result with the provider's cells verbatim, keyed by column label in the
 * provider's order, plus the identifiers AiTrader needs to open the paper elsewhere.
 *
 * @param url the provider's detail page of the paper, for reference
 */
public record DerivativeHit(String wkn, String isin, String name, String url, Map<String, String> cells) {
    public DerivativeHit {
        wkn = wkn == null ? "" : wkn;
        isin = isin == null ? "" : isin;
        name = name == null ? "" : name;
        url = url == null ? "" : url;
        cells = cells == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(cells));
    }

    public String cell(String column) {
        return cells.getOrDefault(column, "");
    }

    /** The best identifier for a broker search: ISIN first, WKN otherwise. */
    public String identifier() {
        return isin.isEmpty() ? wkn : isin;
    }
}
