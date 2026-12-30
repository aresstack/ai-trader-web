package com.aresstack.aitrader.analysis.research.screener;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * What a search found in a market.
 *
 * @param market   short name of the market
 * @param session  the trading day all numbers belong to; null while no share of the market is known
 * @param members  how many shares the market has
 * @param assessed for how many of them every condition could be judged
 * @param hits     in the order of the search
 * @param nearest  the shares that miss the fewest conditions by the least, only when there is no hit
 */
public record SearchResult(StockSearch search, String market, String marketLabel, LocalDate session, int members, int assessed,
                           List<Hit> hits, List<Hit> nearest) {
    /**
     * @param reason why the share is a hit, in one sentence; for the nearest ones what is missing
     * @param fresh  a hit that was none on the trading day before
     */
    public record Hit(StockFacts stock, String reason, boolean fresh) {
    }

    public SearchResult {
        hits = List.copyOf(hits);
        nearest = List.copyOf(nearest);
    }

    public Optional<Hit> hit(String isin) {
        return hits.stream().filter(hit -> hit.stock().isin().equals(isin)).findFirst();
    }

    public long freshHits() {
        return hits.stream().filter(Hit::fresh).count();
    }
}
