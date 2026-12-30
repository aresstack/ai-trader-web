package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Instruments and prices are invented. */
class QuotedFxRatesTest {
    private static final Instrument PAIR = new Instrument("I1", "EUR/USD", "FX", "USD", "", "", BigDecimal.ONE, List.of("A", "B"), "EURUSD", "");
    private final List<String> searched = new ArrayList<>();
    private final List<String> read = new ArrayList<>();

    @Test void readsThePairAtTheFirstVenueWithAPrice() {
        QuotedFxRates rates = rates("B");

        assertEquals("1.25", rates.rate("EUR", "USD").value().toPlainString());
        assertEquals(List.of("I1.A", "I1.B"), read);
        assertEquals("1.25", rates.rate("eur", "usd ").value().toPlainString());
        assertEquals(List.of("I1.A", "I1.B", "I1.B"), read, "the venue that has the price is kept");
        assertEquals(List.of("965275", "EU0009652759", "EUR/USD"), searched);
        assertEquals("0.8", rates.rate("USD", "EUR").value().stripTrailingZeros().toPlainString());
    }

    @Test void aPairWithoutAPriceAnywhereIsNoRate() {
        assertFalse(rates("none").rate("EUR", "USD").available());
        assertFalse(rates("B").rate("EUR", "CHF").available());
    }

    private QuotedFxRates rates(String venueWithPrice) {
        return new QuotedFxRates(query -> {
            searched.add(query);
            return query.equals("EUR/USD") ? List.of(PAIR) : List.of();
        }, instrument -> List.of(listing("A"), listing("B")), listing -> {
            read.add(listing.id().value());
            return listing.exchangeId().equals(venueWithPrice) ? quote(listing) : QuoteSnapshot.unavailable(listing, "kein Kurs");
        }, "Broker", DataQuality.LIVE);
    }

    private static Listing listing(String venue) {
        return new Listing(new ListingId("I1." + venue), "I1", venue, venue, "USD", BigDecimal.ONE);
    }

    private static QuoteSnapshot quote(Listing listing) {
        return new QuoteSnapshot(listing, price("1.24"), price("1.26"), null, null, null);
    }

    private static Sourced<BigDecimal> price(String value) {
        return Sourced.of(new BigDecimal(value), Instant.EPOCH, "Broker", DataQuality.LIVE);
    }
}
