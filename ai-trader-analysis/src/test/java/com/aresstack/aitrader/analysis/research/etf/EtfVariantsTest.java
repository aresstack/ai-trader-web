package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class EtfVariantsTest {
    private static MarketDataSnapshot quote(Listing listing, String bid, String ask) {
        return new MarketDataSnapshot(listing, "realtime", Optional.empty(),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(bid), null, NOW.minusSeconds(5))),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(ask), null, NOW.minusSeconds(3))),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NOW);
    }

    @Test void everyVenueIsPricedWithItsOwnQuoteAndAFailingVenueKeepsItsRow() {
        EtfProduct product = product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)")
                .withInstrument(instrument("DEMO-1", WORLD_ACC, "DEMO01", "Demo Core MSCI World UCITS ETF USD (Acc)"));
        EtfTradeCosts costs = new EtfTradeCosts(costs(request -> flat("12.40")), () -> List.of(special()));
        EtfVariants variants = new EtfVariants(instrument -> List.of(TRADEGATE, XETRA), listing -> {
            if (listing == XETRA) throw new IllegalStateException("Zeitüberschreitung");
            return quote(listing, "99.90", "100.00");
        }, OrderCapabilitiesPort.unknown("nicht angebunden"), costs, Clock.fixed(NOW, ZoneOffset.UTC));
        EtfVariants.Plan plan = new EtfVariants.Plan(Money.eur("2000"), List.of(new BigDecimal("10")), "comdirect", "STANDARD", null, null);

        List<EtfVariants.Variant> loaded = variants.load(product, plan);

        assertEquals(2, loaded.size());
        EtfVariants.Variant tradegate = loaded.get(0);
        assertEquals(0, new BigDecimal("20").compareTo(tradegate.costs().orElseThrow().quantity()));
        assertTrue(tradegate.costs().get().purchasePromotion().applies());
        assertEquals(NOW.minusSeconds(3), tradegate.quoteTime().orElseThrow());
        assertFalse(tradegate.costs().get().gridVerified(), "no confirmed price grid");
        assertTrue(loaded.get(1).costs().isEmpty());
        assertEquals("Zeitüberschreitung", loaded.get(1).note());

        List<EtfVariants.Variant> smaller = variants.reprice(product, loaded, new EtfVariants.Plan(Money.eur("500"), List.of(), "comdirect", "STANDARD", null, null));
        assertEquals(0, new BigDecimal("4").compareTo(smaller.get(0).costs().orElseThrow().quantity()), "500 EUR pay 4 pieces plus 12.40 EUR");
        assertEquals("Zeitüberschreitung", smaller.get(1).note());
    }

    @Test void aProductTheBrokerDoesNotListHasNoVariants() {
        EtfVariants variants = new EtfVariants(instrument -> List.of(), listing -> null, OrderCapabilitiesPort.unknown(""),
                new EtfTradeCosts(costs(request -> flat("0")), List::of), Clock.fixed(NOW, ZoneOffset.UTC));
        assertThrows(IllegalStateException.class, () -> variants.load(product(WORLD_ACC, "Demo MSCI World UCITS ETF"),
                new EtfVariants.Plan(Money.eur("2000"), List.of(), "", "", null, null)));
    }
}
