package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class TbmxTickHistoryPortTest {
    private final TbmxTickHistoryPort port = new TbmxTickHistoryPort(null);
    private final Listing listing = new Listing(new ListingId("SYNTH.TEST"), "SYNTH", "TEST", "Test", "EUR", null);
    private final TickHistoryRequest request = new TickHistoryRequest(Instant.parse("2026-12-17T23:00:00Z"), 2000);

    @Test void topicMatchesTheWebWidget() {
        assertEquals("{\"type\":\"tickHistory\",\"token\":\"-\",\"id\":\"SYNTH.TEST\","
                + "\"range\":\"2026-12-17T23:00:00Z/now\",\"limit\":2000}", port.topic(listing, request));
    }

    @Test void readsTimePriceAndSizeInDeliveryOrder() {
        TickHistorySnapshot snapshot = port.decode(listing, request, "{\"ticks\":["
                + "{\"time\":1000,\"price\":12.345678901234,\"size\":250},"
                + "{\"time\":1000,\"price\":12.345678901234,\"size\":250},"
                + "{\"time\":\"2026-12-18T09:00:00.123Z\",\"price\":12.4}]}");
        assertEquals(3, snapshot.ticks().size(), "equal trades stay two trades");
        assertEquals(Instant.ofEpochMilli(1000), snapshot.ticks().get(0).time());
        assertEquals(0, new BigDecimal("12.345678901234").compareTo(snapshot.ticks().get(0).price()));
        assertEquals(0, new BigDecimal("250").compareTo(snapshot.ticks().get(0).size()));
        assertEquals(Instant.parse("2026-12-18T09:00:00.123Z"), snapshot.ticks().get(2).time());
        assertNull(snapshot.ticks().get(2).size(), "missing size is unknown, not zero");
        assertEquals(0, snapshot.incomplete());
    }

    @Test void countsEntriesWithoutTimeOrPriceAsIncomplete() {
        TickHistorySnapshot snapshot = port.decode(listing, request, "{\"ticks\":["
                + "{\"price\":1,\"size\":1},{\"time\":1,\"size\":1},{\"time\":\"gestern\",\"price\":1},"
                + "{\"time\":2,\"price\":1,\"size\":1}]}");
        assertEquals(1, snapshot.ticks().size());
        assertEquals(3, snapshot.incomplete());
    }

    @Test void missingListIsAnEmptyWindowButMalformedAnswersFail() {
        assertTrue(port.decode(listing, request, "{}").ticks().isEmpty());
        assertTrue(port.decode(listing, request, "{\"ticks\":[]}").ticks().isEmpty());
        assertThrows(IllegalStateException.class, () -> port.decode(listing, request, "{\"ticks\":5}"));
        assertThrows(IllegalStateException.class, () -> port.decode(listing, request, "[]"));
        assertThrows(IllegalStateException.class, () -> port.decode(listing, request, "{"));
    }

    @Test void subscribingWithoutConnectionFailsClearly() {
        assertThrows(IllegalStateException.class, () -> port.subscribe(listing, request, s -> { }, e -> { }));
    }
}
