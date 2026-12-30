package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.research.screener.StockFigures;

import java.util.Collection;
import java.util.Map;
import java.util.function.Consumer;

/** The figures of a whole market's companies, by ISIN, so a screener can sort by them. */
public interface StockFiguresPort {
    /** The state shipped with the application; read from its resources, no request. */
    Map<String, StockFigures> shipped();

    /**
     * Reads the companies that have reported since the figures known of them, and those of which none are known. Slow;
     * call from a worker thread.
     *
     * @param known what is known so far, by ISIN
     * @param found takes the figures of each company as soon as they are read
     * @throws IllegalStateException with a readable reason when the source could not be read; what was found until then counts
     */
    void load(Collection<String> isins, Map<String, StockFigures> known, Consumer<StockFigures> found);
}
