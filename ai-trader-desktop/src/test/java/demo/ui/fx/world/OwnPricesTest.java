package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnPricesTest {
    private static final Company ONE = new Company("XX0000DEMOA9", "Eins", List.of(), "US", Company.Market.US, 3);
    private static final Company TWO = new Company("XX0000DEMOB7", "Zwei", List.of(), "DE", Company.Market.DE, 3);
    private final Map<String, DailySeries> stored = new HashMap<>();
    private final List<Set<String>> told = new ArrayList<>();
    private boolean connected = true;
    private Instant readAt = Instant.parse("2026-12-30T10:00:00Z");

    private final OwnPrices prices = new OwnPrices(() -> Optional.of(new DailyHistory() {
        @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
            if (!connected) throw new IllegalStateException("offline");
            Listing listing = new Listing(new ListingId(isin), isin, "X", "Demo", market.currency(), BigDecimal.ONE);
            stored.put(isin, new DailySeries(isin, isin, "", name, "", listing, true, LocalDate.of(2026, 1, 1),
                    List.of(new DailyBar(LocalDate.of(2026, 12, 29), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, null)), readAt));
            return Optional.of(stored.get(isin));
        }
        @Override public Optional<DailySeries> stored(String isin, HomeMarket market) { return Optional.ofNullable(stored.get(isin)); }
    }), told::add);

    @Test void sharesWithNewPricesAreToldTogetherAndOnlyOnce() {
        assertTrue(prices.read(List.of(ONE, TWO)));
        assertEquals(List.of(Set.of(ONE.isin(), TWO.isin())), told);

        assertFalse(prices.read(List.of(ONE, TWO)), "nothing was read again");
        assertEquals(1, told.size());
        readAt = readAt.plusSeconds(1200);
        assertTrue(prices.read(List.of(TWO)));
        assertEquals(Set.of(TWO.isin()), told.get(1));
    }

    @Test void withoutAConnectionItStopsQuietly() {
        connected = false;

        assertFalse(prices.read(List.of(ONE, TWO)));
        assertEquals(List.of(), told);
    }
}
