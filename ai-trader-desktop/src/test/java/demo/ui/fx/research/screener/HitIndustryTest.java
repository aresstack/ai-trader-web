package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The two industry columns of the imported lists, on the invented American market. */
class HitIndustryTest {
    @Test void aHitShowsItsIndustryAndHowFarItsDayIsFromThatOfItsSector() throws InterruptedException {
        try (DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING)) {
            // Nothing is known yet: the columns stay empty, and nobody is asked for them.
            assertSame(HitIndustry.NONE, HitIndustry.of(demo.desk(), "DEMOX"));
            MarketFacts market = demo.full(DemoMarkets.US);
            StockFacts share = market.stocks().stream().filter(stock -> !stock.symbol().isBlank() && stock.sector().isPresent() && !stock.industry().isBlank())
                    .findFirst().orElseThrow();
            HitIndustry hit = HitIndustry.of(demo.desk(), share.symbol().toLowerCase());
            assertEquals(share.industry(), hit.industry());
            double gap = market.change(share, 1, 0) - market.sectorChange(share, 1, 0);
            assertEquals(gap, hit.points().doubleValue(), 0.006);
            assertTrue(hit.gap().isEmpty() || hit.gap().startsWith(gap < 0 ? "−" : "+") || hit.gap().equals("0,0"), hit.gap());
            assertTrue(hit.detail().contains("Branche " + share.sector().orElseThrow().label()), hit.detail());

            assertSame(HitIndustry.NONE, HitIndustry.of(demo.desk(), "UNKNOWN"));
            assertSame(HitIndustry.NONE, HitIndustry.of(null, share.symbol()));
        }
    }
}
