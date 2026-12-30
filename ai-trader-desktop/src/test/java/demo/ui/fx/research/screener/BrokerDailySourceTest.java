package demo.ui.fx.research.screener;

import com.aresstack.aitrader.application.research.history.CachedDailyHistory;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The daily bars and the running quote of one connection agree about the close of the day before. */
class BrokerDailySourceTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);

    @Test void theQuoteOfTheDayStatesTheCloseBefore() {
        // In the middle of New York's session, and an hour before Xetra closes.
        try (DemoMarkets demo = DemoMarkets.open("2026-12-29T15:30:00Z")) {
            BrokerDailySource source = new BrokerDailySource(demo.context, 0);
            for (String market : List.of(DemoMarkets.US, DemoMarkets.GERMAN)) {
                for (HistoryGroup.Member share : demo.services.find(IndexUniverses.class).orElseThrow().group(market).orElseThrow().members()) {
                    CachedDailyHistory.Target target = source.resolve(share.isin(), share.name(), share.market()).orElseThrow();
                    List<DailyBar> bars = source.bars(target, TODAY.minusDays(10), share.market());
                    assertEquals(TODAY, bars.getLast().session(), share.name());
                    BigDecimal before = bars.get(bars.size() - 2).close();
                    assertEquals(0, before.compareTo(source.previousClose(target, TODAY, share.market()).orElseThrow()), share.name());
                    assertEquals(Optional.empty(), source.previousClose(target, TODAY.minusDays(1), share.market()), "a quote speaks of its own day only");
                }
            }
        }
    }
}
