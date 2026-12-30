package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TradingVenueTest {
    @Test void theCodesOfDifferentProvidersMeet() {
        assertTrue(TradingVenue.same("ETR", "XTR"));
        assertTrue(TradingVenue.same("stu", " STG "));
        assertTrue(TradingVenue.same("LIVE", "live"), "an exchange nobody knows is still the same as itself");
        assertFalse(TradingVenue.same("FRA", "XTR"));
        assertFalse(TradingVenue.same("LIVE", "GAT"), "two unknown exchanges are not the same");
        assertFalse(TradingVenue.same(null, "FRA"));
        assertFalse(TradingVenue.same("FRA", null));
    }

    @Test void anExchangeIsNamedAsPeopleCallIt() {
        assertEquals("Xetra", TradingVenue.nameOf("ETR"));
        assertEquals("Tradegate", TradingVenue.nameOf("tdg"));
        assertEquals("GAT", TradingVenue.nameOf("GAT"));
        assertEquals("XTR", TradingVenue.of("xetra").orElseThrow().code());
        assertEquals(Optional.empty(), TradingVenue.of(""));
        assertEquals(Optional.empty(), TradingVenue.of(null));
    }

    @Test void everyCodeStandsForOneExchange() {
        Set<String> codes = new HashSet<>();
        for (TradingVenue venue : TradingVenue.values()) {
            assertEquals(venue, TradingVenue.of(venue.code()).orElseThrow());
            assertTrue(codes.add(venue.code()), venue.code());
        }
    }
}
