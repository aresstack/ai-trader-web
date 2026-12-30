package com.aresstack.aitrader.application.research.history;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class HomeMarketTest {
    private static Listing listing(String exchange, String venue, String currency) {
        return new Listing(new ListingId("DEMO@" + exchange), "DEMO", exchange, venue, currency, BigDecimal.ONE);
    }

    private static String chosen(HomeMarket market, Listing... listings) {
        return market.choose(List.of(listings)).map(Listing::exchangeId).orElse("");
    }

    @Test void aGermanShareIsReadAtXetraWhateverABrokerCallsIt() {
        Listing frankfurt = listing("FRA", "Frankfurt", "EUR"), tradegate = listing("TDG", "Tradegate", "EUR");
        for (String xetra : List.of("XTR", "ETR", "XETR", "XETRA")) {
            assertEquals(xetra, chosen(HomeMarket.GERMANY, frankfurt, tradegate, listing(xetra, "Xetra", "EUR")));
        }
        assertEquals("FRA", chosen(HomeMarket.GERMANY, tradegate, frankfurt), "without Xetra Frankfurt will do");
        assertEquals("FRA", chosen(HomeMarket.GERMANY, listing("XTR", "Xetra", "USD"), frankfurt), "in another currency it is no home venue");
        assertEquals("TDG", chosen(HomeMarket.GERMANY, tradegate));
    }

    @Test void frankfurtStandsInForXetraAndNobodyForNasdaq() {
        assertTrue(HomeMarket.GERMANY.standIn(listing("FRA", "Frankfurt", "EUR")));
        assertTrue(Stream.of("XTR", "ETR", "xetra").noneMatch(code -> HomeMarket.GERMANY.standIn(listing(code, "Xetra", "EUR"))));
        assertFalse(HomeMarket.US.standIn(listing("NNM", "Nasdaq", "USD")));
    }
}
