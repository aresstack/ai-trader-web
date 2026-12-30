package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.research.screener.SearchResult.Hit;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The offered searches over the whole invented American market: something to show on any evening, in words a person reads. */
class ReadySearchesTest {
    @Test void everySearchShowsSomethingAndSaysWhy() {
        for (String evening : new String[] {"2026-12-30T22:00:00Z", "2027-02-10T22:00:00Z", "2027-05-18T21:00:00Z"}) {
            MarketFacts market = Shares.demo(evening);
            assertEquals(60, market.stocks().size());
            assertNotNull(market.session());
            int filled = 0;
            for (StockSearch search : ReadySearches.all()) {
                SearchResult result = SearchRun.run(search, market);
                assertFalse(result.hits().isEmpty() && result.nearest().isEmpty(), search.name() + " shows nothing on " + evening);
                assertTrue(result.assessed() >= 55, search.name() + " judged only " + result.assessed());
                if (!result.hits().isEmpty()) filled++;
                Set<String> seen = new HashSet<>();
                for (Hit hit : result.hits().isEmpty() ? result.nearest() : result.hits()) {
                    assertTrue(seen.add(hit.stock().isin()), "a share is a hit once");
                    assertFalse(hit.reason().isBlank());
                    assertFalse(hit.reason().contains("NaN") || hit.reason().contains("unbekannt") || hit.reason().contains("_"), hit.reason());
                }
            }
            assertTrue(filled >= 7, "only " + filled + " searches have hits on " + evening);
        }
    }
}
