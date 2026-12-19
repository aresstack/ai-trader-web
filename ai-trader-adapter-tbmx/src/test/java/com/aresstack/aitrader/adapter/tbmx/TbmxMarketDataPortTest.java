package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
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

    @Test void requestsTickerWithMarketDepth() throws Exception {
        com.fasterxml.jackson.databind.JsonNode topic = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(port.depthTopic(listing, 10));
        assertEquals("ticker", topic.path("type").asText());
        assertEquals("SYNTH.TEST", topic.path("id").asText());
        assertEquals(10, topic.path("marketDepth").asInt());
    }

    @Test void decodesBookSidesWithUnpricedAndInvalidLines() {
        MarketDepthUpdate update = port.decodeDepth("{\"qualityId\":\"realtime\","
                + "\"bid\":{\"price\":9},"
                + "\"bidBook\":[{\"price\":10,\"size\":5,\"time\":1000},{\"price\":0,\"size\":7},{\"size\":3},"
                + "{\"price\":9.5,\"size\":2,\"mmid\":\"MM\",\"count\":3}],"
                + "\"askBook\":[]}");
        MarketDepthUpdate.Snapshot snapshot = assertInstanceOf(MarketDepthUpdate.Snapshot.class, update);
        assertEquals("realtime", snapshot.quality());
        assertEquals(3, snapshot.bids().size());
        BookEntry first = snapshot.bids().get(0);
        assertEquals(BookSide.BID, first.side());
        assertEquals(0, BigDecimal.TEN.compareTo(first.price().orElseThrow()));
        assertEquals(Instant.ofEpochMilli(1000), first.time().orElseThrow());
        assertTrue(snapshot.bids().get(1).unpriced());
        assertEquals("MM", snapshot.bids().get(2).marketMaker().orElseThrow());
        assertEquals(3, snapshot.bids().get(2).orderCount().getAsInt());
        assertTrue(snapshot.asks().isEmpty());
    }

    @Test void levelOneOnlyIsNotReportedAsDepth() {
        MarketDepthUpdate update = port.decodeDepth("{\"qualityId\":\"delayed\",\"bid\":{\"price\":9,\"size\":100},"
                + "\"ask\":{\"price\":10,\"size\":100}}");
        MarketDepthUpdate.NotProvided missing = assertInstanceOf(MarketDepthUpdate.NotProvided.class, update);
        assertEquals("delayed", missing.quality());
        assertThrows(IllegalStateException.class, () -> port.decodeDepth("[]"));
    }
}
