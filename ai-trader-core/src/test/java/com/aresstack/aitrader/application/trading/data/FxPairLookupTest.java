package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The currency pair is found by its securities number first and never guessed. Instruments are invented. */
class FxPairLookupTest {
    private static final Instrument SPOT = instrument("I1", "Euro / US-Dollar", "965275", "EU0009652759", "");
    private static final Instrument WARRANT = instrument("I2", "Call auf EUR/USD", "DEMO01", "DE000DEMO017", "");
    private static final Instrument NAMED = instrument("I3", "EUR/USD", "", "", "EURUSD");

    @Test void theSecuritiesNumberNamesThePairAmongAllTheCertificatesOnIt() {
        List<String> asked = new ArrayList<>();
        Map<String, List<Instrument>> answers = Map.of("965275", List.of(SPOT), "EUR/USD", List.of(WARRANT, WARRANT, WARRANT));

        FxPairLookup.Result result = FxPairLookup.look(query -> {
            asked.add(query);
            return answers.getOrDefault(query, List.of());
        }, FxPairLookupTest::listings, "EUR", "USD");

        assertEquals("I1.FX", result.first().orElseThrow().id().value());
        assertEquals(List.of("965275"), asked, "found at the first question");
        assertEquals(2, result.listings().size());
    }

    @Test void theSpellingsFollowWhenTheNumberIsUnknownToTheAccess() {
        FxPairLookup.Result result = FxPairLookup.look(query -> query.equals("EUR/USD") ? List.of(WARRANT, NAMED) : List.of(),
                FxPairLookupTest::listings, "EUR", "USD");

        assertEquals("I3.FX", result.first().orElseThrow().id().value());
    }

    /** So the access calls the spot price of a pair; the certificates on it carry more words. */
    @Test void aCrossRateIsThePairItself() {
        Instrument cross = instrument("I4", "FX Cross Rate EUR/CHF", "", "", "");
        Instrument other = instrument("I5", "Faktor-Zertifikat auf FX Cross Rate EUR/CHF", "DEMO02", "", "");
        FxPairLookup.Result result = FxPairLookup.look(query -> query.equals("EUR/CHF") ? List.of(other, cross) : List.of(),
                FxPairLookupTest::listings, "EUR", "CHF");

        assertEquals("I4.FX", result.first().orElseThrow().id().value());
    }

    @Test void nothingFoundIsNoListingAndAReportOfWhatCameBack() {
        FxPairLookup.Result result = FxPairLookup.look(query -> {
            if (query.equals("EURUSD")) throw new IllegalStateException("Suche nicht möglich");
            return query.equals("EUR/USD") ? List.of(WARRANT) : List.of();
        }, FxPairLookupTest::listings, "EUR", "USD");

        assertTrue(result.first().isEmpty());
        assertEquals(4, result.report().size());
        assertTrue(result.report().get(0).startsWith("Suche „965275“: 0 Treffer"), result.report().get(0));
        assertTrue(result.report().get(2).contains("1 Treffer, davon 0 das Paar; Call auf EUR/USD (Symbol –, WKN DEMO01"), result.report().get(2));
        assertEquals("Suche „EURUSD“: Suche nicht möglich", result.report().get(3));
    }

    @Test void aPairWithoutAListingIsNotFound() {
        FxPairLookup.Result result = FxPairLookup.look(query -> List.of(SPOT), instrument -> List.of(), "EUR", "USD");

        assertTrue(result.first().isEmpty());
        assertTrue(result.report().contains("Euro / US-Dollar (Symbol –, WKN 965275, ISIN EU0009652759, –): kein Handelsplatz"), result.report().toString());
    }

    private static Instrument instrument(String id, String name, String wkn, String isin, String symbol) {
        return new Instrument(id, name, "FX", "USD", isin, wkn, BigDecimal.ONE, List.of("FX", "FX2"), symbol, "");
    }

    private static List<Listing> listings(Instrument instrument) {
        return List.of(new Listing(new ListingId(instrument.id() + ".FX"), instrument.id(), "FX", "Devisen", "USD", BigDecimal.ONE),
                new Listing(new ListingId(instrument.id() + ".FX2"), instrument.id(), "FX2", "Devisen 2", "USD", BigDecimal.ONE));
    }
}
