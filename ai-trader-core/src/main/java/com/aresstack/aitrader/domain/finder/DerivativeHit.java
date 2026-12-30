package com.aresstack.aitrader.domain.finder;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One row of a finder result with the provider's cells verbatim, keyed by column label in the
 * provider's order, plus the identifiers AiTrader needs to open the paper elsewhere.
 *
 * @param url the provider's detail page of the paper, for reference
 */
public record DerivativeHit(String wkn, String isin, String name, String url, Map<String, String> cells) {
    /** As it is written in Germany, "1.234,56". */
    private static final Pattern NUMBER = Pattern.compile("\\d[\\d.]*(?:,\\d+)?");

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

    /** A price or another number in this column, e.g. 4.87 for "4,87 EUR", however the column is written; empty when there is none above zero. */
    public Optional<BigDecimal> amount(String column) {
        return cells.entrySet().stream().filter(cell -> cell.getKey().strip().equalsIgnoreCase(column)).findFirst()
                .map(cell -> NUMBER.matcher(cell.getValue())).filter(Matcher::find)
                .map(number -> new BigDecimal(number.group().replace(".", "").replace(',', '.'))).filter(value -> value.signum() > 0);
    }

    /** The best identifier for a broker search: ISIN first, WKN otherwise. */
    public String identifier() {
        return isin.isEmpty() ? wkn : isin;
    }
}
