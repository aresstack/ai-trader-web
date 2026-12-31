package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;

import java.util.HashMap;
import java.util.Map;

/** The indexes of a window: each is the same row in every list, so its price runs in all of them at once. */
final class IndexRows {
    private final Map<String, IndexRow> rows = new HashMap<>();

    /** @param prices the stored days of the indexes; null while nobody has read any */
    IndexRow of(IndexEntry entry, MarketFacts prices) {
        String isin = entry.index().isin();
        IndexRow row = rows.computeIfAbsent(isin, unknown -> new IndexRow(entry));
        row.entry(entry);
        if (prices != null) prices.find(isin).ifPresent(row::stored);
        return row;
    }

    /** Null for an index no list has shown yet. */
    IndexRow get(String isin) {
        return rows.get(isin);
    }
}
