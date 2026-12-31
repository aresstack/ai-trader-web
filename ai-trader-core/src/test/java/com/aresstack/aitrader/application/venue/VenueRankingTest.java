package com.aresstack.aitrader.application.venue;

import com.aresstack.aitrader.application.venue.VenueRanking.Basis;
import com.aresstack.aitrader.application.venue.VenueRanking.Choice;
import com.aresstack.aitrader.application.venue.VenueRanking.Facts;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The rule alone: what is known about the venues decides, never their names. */
class VenueRankingTest {
    private static final Facts XETRA = facts("XTR", false, "9000", "10.00", "10.01"), NASDAQ = facts("NAS", false, "4000000", null, null),
            STUTTGART = facts("STG", false, "120", "10.00", "10.10");

    private static Facts facts(String exchange, boolean direct, String traded, String bid, String ask) {
        return new Facts(new Listing(new ListingId("DEMO." + exchange), "DEMO", exchange, exchange, "EUR", null), direct, number(traded), number(bid), number(ask));
    }

    private static BigDecimal number(String text) {
        return text == null ? null : new BigDecimal(text);
    }

    private static String best(boolean product, Basis basis, Facts... venues) {
        Choice choice = VenueRanking.best(product, List.of(venues)).orElseThrow();
        assertEquals(basis, choice.basis());
        return choice.listing().exchangeId();
    }

    @Test void aShareStandsWhereMostIsTraded() {
        assertEquals("NAS", best(false, Basis.VOLUME, XETRA, NASDAQ, STUTTGART), "an American share, although nobody quotes it there in the morning");
        assertEquals("XTR", best(false, Basis.VOLUME, STUTTGART, XETRA));
        assertEquals("STG", best(false, Basis.VOLUME, STUTTGART, facts("LT", true, null, "10.00", "10.01")), "a bank that counts nothing cannot be compared");
        assertEquals("STG", best(false, Basis.VOLUME, STUTTGART, facts("XTR", false, "120", null, null)), "of equals the first one");
    }

    @Test void withoutCountedTradesTheClosestPricesDecide() {
        assertEquals("TDG", best(false, Basis.SPREAD, facts("XTR", false, null, "10.00", "10.20"), facts("TDG", false, "0", "10.00", "10.02")));
        assertEquals("A", best(false, Basis.SPREAD, facts("A", false, null, "100.00", "100.10"), facts("B", false, null, "1.00", "1.05")), "in parts of the price");
        assertTrue(VenueRanking.best(false, List.of(facts("XTR", false, null, null, null), facts("TDG", false, null, "10.00", null))).isEmpty(),
                "nothing known: no venue is preferred by its name");
    }

    @Test void aWarrantStandsWithItsIssuer() {
        Facts issuer = facts("LT", true, null, "1.25", "1.33");
        assertEquals("LT", best(true, Basis.ISSUER, facts("STG", false, "500", "1.26", "1.32"), issuer), "his trades cannot be compared, his price counts");
        assertEquals("LT", best(true, Basis.ISSUER, STUTTGART, facts("LT", true, null, "1.25", null)), "he only buys back");
        assertEquals("STG", best(true, Basis.SPREAD, facts("FRA", false, null, "1.20", "1.40"), facts("STG", false, null, "1.25", "1.33"), facts("LT", true, null, null, null)),
                "he quotes nothing, somebody else does");
        assertEquals("LT", best(true, Basis.ISSUER, facts("STG", false, null, null, null), facts("LT", true, null, null, null)), "at night all are silent");
        assertEquals("FRA", best(true, Basis.VOLUME, facts("STG", false, "10", null, null), facts("FRA", false, "40", null, null)), "without him the trades decide");
    }
}
