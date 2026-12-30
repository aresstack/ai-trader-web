package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DirectTradingTest {
    @ParameterizedTest
    @CsvSource(textBlock = """
            XTR, Xetra,              BNP Paribas,      XTR|Xetra
            STU, Stuttgart,          Morgan Stanley,   STU|Stuttgart
            LSX, LS Exchange,        '',               LSX|LS Exchange
            BNP, BNP Paribas,        BNP Paribas,      BNP|BNP Paribas|LiveTrading
            SGE, Société Générale,   '',               SGE|Société Générale|LiveTrading
            LTR, LiveTrading,        '',               LTR|LiveTrading|LiveTrading
            BAA, Baader Bank,        '',               BAA|Baader Bank|LiveTrading
            XTR, XTR,                '',               XTR""")
    void aVenueIsNamedInEveryWayAPriceListMayUse(String id, String venue, String issuer, String names) {
        assertEquals(names, DirectTrading.names(listing(id, venue), issuer));
    }

    @Test void withoutAVenueThereIsNoName() {
        assertEquals("", DirectTrading.names(null, "BNP Paribas"));
    }

    private static Listing listing(String id, String venue) {
        return new Listing(new ListingId("i." + id), "i", id, venue, "EUR", BigDecimal.ONE);
    }
}
