package com.aresstack.aitrader.domain.research.screener;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * One hit of a screener run exactly as the provider listed it.
 *
 * @param rank     position in the provider's order within this run, starting at 1
 * @param symbol   the provider's ticker symbol
 * @param exchange exchange of the listing when the table states it, otherwise empty
 * @param company  company name when the table states it, otherwise empty
 * @param earnings the earnings date of the row; {@link EarningsDate#unknown()} when the table has none
 * @param cells    every cell by column heading, verbatim, in table order
 */
public record ScreenerRow(int rank, String symbol, String exchange, String company, EarningsDate earnings,
                          Map<String, String> cells) {
    public ScreenerRow {
        if (symbol == null || symbol.isBlank()) throw new IllegalArgumentException("symbol is required.");
        symbol = symbol.strip().toUpperCase(Locale.ROOT);
        exchange = exchange == null ? "" : exchange.strip();
        company = company == null ? "" : company.strip();
        earnings = earnings == null ? EarningsDate.unknown() : earnings;
        cells = cells == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(cells));
    }

    /** Identifies the listing inside one run: the same symbol on another exchange is another listing. */
    public String listingKey() {
        return symbol + "|" + exchange.toUpperCase(Locale.ROOT);
    }

    public ScreenerRow withRank(int value) {
        return new ScreenerRow(value, symbol, exchange, company, earnings, cells);
    }
}
