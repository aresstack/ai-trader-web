package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class TbmxHistoricalDataPortTest {
    private final TbmxHistoricalDataPort port = new TbmxHistoricalDataPort(null);
    private final Listing listing = new Listing(new ListingId("SYNTH.TEST"),
            "SYNTH", "TEST", "Test", "EUR", null);
    private final HistoryRequest request = new HistoryRequest(LocalDate.of(2026, 12, 1),
            AggregationPeriod.FIVE_MINUTES);

    @Test void preservesFractionalPricesAndVolume() {
        String payload = "{\"aggregates\":[{\"time\":1000,\"open\":12.34567890123456789,"
                + "\"high\":13,\"low\":12,\"close\":12.5,\"volume\":0.25}],"
                + "\"expectedClosingTime\":2000}";
        HistoricalDataSnapshot snapshot = port.decode(listing, request, payload);
        assertEquals(1, snapshot.candles().size());
        assertEquals(0, new BigDecimal("12.34567890123456789").compareTo(snapshot.candles().get(0).open()));
        assertEquals(0, new BigDecimal("0.25").compareTo(snapshot.candles().get(0).volume()));
        assertEquals(Instant.ofEpochMilli(1000), snapshot.candles().get(0).time());
        assertEquals(Instant.ofEpochMilli(2000), snapshot.expectedClosingTime());
        assertNull(snapshot.lastAggregateEndTime());
    }

    @Test void refusesIncompleteOrMalformedDataInsteadOfDroppingCandles() {
        assertThrows(IllegalStateException.class, () -> port.decode(listing, request,
                "{\"aggregates\":[{\"time\":1000,\"open\":1,\"high\":1,\"low\":1,\"close\":1}]}"));
        assertThrows(IllegalStateException.class, () -> port.decode(listing, request, "{}"));
        assertThrows(IllegalStateException.class, () -> port.decode(listing, request, "{"));
    }

    @Test void acceptsEmptyHistoryAndKeepsUnknownFactor() {
        HistoricalDataSnapshot snapshot = port.decode(listing, request, "{\"aggregates\":[]}");
        assertTrue(snapshot.candles().isEmpty());
        assertNull(snapshot.listing().priceFactor());
    }
}
