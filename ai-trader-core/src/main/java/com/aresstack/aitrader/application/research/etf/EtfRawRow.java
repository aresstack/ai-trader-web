package com.aresstack.aitrader.application.research.etf;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One row of an ETF table as a provider's reader understood it: identifiers and name verbatim,
 * numbers already in plain units. What the table does not state is empty or {@code null}.
 *
 * @param indexName      the tracked index when the table has a column for it; empty otherwise
 * @param ongoingCharges ongoing charges in percent per year
 * @param averageVolume  average daily turnover in shares
 * @param cells          every cell of the row keyed by its column heading, for display
 */
public record EtfRawRow(String isin, String wkn, String ticker, String name, String indexName, BigDecimal ongoingCharges,
                        Money fundVolume, BigDecimal averageVolume, Map<String, String> cells) {
    public EtfRawRow {
        isin = isin == null ? "" : isin.strip();
        wkn = wkn == null ? "" : wkn.strip();
        ticker = ticker == null ? "" : ticker.strip();
        name = name == null ? "" : name.strip();
        indexName = indexName == null ? "" : indexName.strip();
        cells = cells == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(cells));
    }

    public boolean identified() {
        return !isin.isEmpty() || !wkn.isEmpty() || !ticker.isEmpty();
    }
}
