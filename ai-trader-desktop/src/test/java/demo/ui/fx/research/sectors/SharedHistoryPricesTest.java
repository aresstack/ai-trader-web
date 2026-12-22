package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.sectors.IndexSectorSource;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Member prices come from the shared history, the index and the fallback from the broker; all data invented. */
class SharedHistoryPricesTest {
    private static final LocalDate LAST = LocalDate.of(2026, 12, 21);
    private final List<String> asked = new ArrayList<>();
    private final List<String> direct = new ArrayList<>();
    private Optional<DailyHistory> shared = Optional.of((isin, name, market, sessions) -> {
        asked.add(isin + "@" + market.id() + "/" + sessions);
        if (isin.endsWith("99")) return Optional.empty();
        List<DailyBar> bars = new ArrayList<>();
        for (int back = 39; back >= 0; back--) bars.add(new DailyBar(LAST.minusDays(back), null, null, null, BigDecimal.valueOf(100 + 40 - back), null));
        Listing listing = new Listing(new ListingId("L-" + isin), "I-" + isin, "TST", "Testbörse", market.currency(), BigDecimal.ONE);
        return Optional.of(new DailySeries(isin, "I-" + isin, "DTS", "DEMO " + isin, "", listing, true, LAST.minusDays(39), bars, Instant.EPOCH));
    });
    private final SharedHistoryPrices prices = new SharedHistoryPrices(() -> shared, (isin, name) -> {
        direct.add(isin);
        return Optional.of(new IndexSectorSource.Series("DIR", "EUR", List.of()));
    });

    @Test void membersAreReadFromTheSharedHistoryOnTheHomeMarketOfTheirUniverse() {
        IndexSectorSource.Series series = prices.closes("XX0000000011", "DEMO Alpha", "sp500").orElseThrow();
        assertEquals(List.of("XX0000000011@us/" + SharedHistoryPrices.SESSIONS), asked);
        assertEquals("DTS", series.symbol());
        assertEquals("USD", series.currency());
        assertEquals(SharedHistoryPrices.SESSIONS, series.closes().size());
        assertEquals(LAST, series.closes().get(series.closes().size() - 1).session());
        prices.closes("XX0000000012", "DEMO Beta", "dax");
        assertEquals("XX0000000012@de/" + SharedHistoryPrices.SESSIONS, asked.get(1));
        assertTrue(prices.closes("XX0000000099", "DEMO fehlt", "dax").isEmpty(), "unknown stays unknown");
        assertTrue(direct.isEmpty());
        // The same market identity as the screener, so both share one stored history per security.
        prices.closes("XX0000000013", "DEMO Gamma", "eurostoxx50");
        assertEquals("XX0000000013@eur/" + SharedHistoryPrices.SESSIONS, asked.get(3));
        assertEquals("eur", prices.market("stoxx600"));
        assertEquals("us", prices.market("nasdaq100"));
        assertEquals("de", prices.market("hdax"));
    }

    @Test void theIndexAndAMissingHistoryGoTheDirectWay() {
        assertEquals("DIR", prices.closes("XX0000000001", "TEST Index").orElseThrow().symbol());
        shared = Optional.empty();
        assertEquals("DIR", prices.closes("XX0000000011", "DEMO Alpha", "dax").orElseThrow().symbol());
        assertEquals(List.of("XX0000000001", "XX0000000011"), direct);
        assertTrue(asked.isEmpty());
    }
}
