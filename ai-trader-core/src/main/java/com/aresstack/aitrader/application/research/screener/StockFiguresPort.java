package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.research.screener.StockFigures;

import java.util.Collection;
import java.util.Map;

/**
 * The figures of many companies at once, by ISIN. Unlike the pages about a single company this answers for a whole
 * market with few requests, so a screener can sort by it.
 */
public interface StockFiguresPort {
    /** The state shipped with the application; read from its resources, no request. */
    Map<String, StockFigures> shipped();

    /**
     * The current figures of these shares as far as the source knows them. Slow; call from a worker thread.
     *
     * @throws IllegalStateException with a readable reason when the source could not be read
     */
    Map<String, StockFigures> load(Collection<String> isins);
}
