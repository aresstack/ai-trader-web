package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class TbmxMarketDataPortTest {
    private final TbmxMarketDataPort port = new TbmxMarketDataPort(null);
    private final Listing listing = new Listing(new ListingId("SYNTH.TEST"),
            "SYNTH", "TEST", "Test", "EUR", null);

    @Test void mapsQuoteObjectsAndIndependentTimestamps() {
        MarketDataSnapshot snapshot = port.decode(listing,
                "{\"qualityId\":\"realtime\",\"last\":{\"price\":12.34567890123456789,\"time\":1000,\"size\":2},"
                + "\"bid\":{\"price\":12,\"time\":2000},\"ask\":{\"price\":13,\"time\":3000},"
                + "\"pre\":{\"price\":10},\"open\":{\"price\":11},\"high\":{\"price\":14},"
                + "\"low\":{\"price\":9},\"dayTotalSize\":15}");
        assertEquals(0, new BigDecimal("12.34567890123456789").compareTo(snapshot.last().get().price()));
        assertEquals(Instant.ofEpochMilli(1000), snapshot.last().get().time());
        assertEquals(Instant.ofEpochMilli(2000), snapshot.bid().get().time());
        assertEquals(Instant.ofEpochMilli(3000), snapshot.ask().get().time());
        assertEquals(0, BigDecimal.TEN.compareTo(snapshot.previousClose().get()));
        assertEquals(0, BigDecimal.valueOf(11).compareTo(snapshot.open().get()));
        assertEquals(0, BigDecimal.valueOf(14).compareTo(snapshot.high().get()));
        assertEquals(0, BigDecimal.valueOf(9).compareTo(snapshot.low().get()));
        assertEquals(0, BigDecimal.valueOf(15).compareTo(snapshot.dayVolume().get()));
        assertTrue(snapshot.receivedAt().isAfter(snapshot.last().get().time()));
    }

    @Test void keepsMissingValuesAbsentAndRejectsInvalidRoot() {
        MarketDataSnapshot snapshot = port.decode(listing, "{}");
        assertTrue(snapshot.last().isEmpty());
        assertTrue(snapshot.previousClose().isEmpty());
        assertTrue(snapshot.dayVolume().isEmpty());
        assertThrows(IllegalStateException.class, () -> port.decode(listing, "[]"));
    }
}
