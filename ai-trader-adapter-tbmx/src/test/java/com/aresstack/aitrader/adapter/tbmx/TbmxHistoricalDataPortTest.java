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

    @Test void recognisesCoarserCandlesThanRequestedFromTheEndOfTheLastOne() {
        // Five-minute candles asked over too long a range: the provider answers with quarter hours.
        long quarter = 15 * 60_000L;
        String payload = "{\"aggregates\":[{\"time\":0,\"open\":1,\"high\":1,\"low\":1,\"close\":1,\"volume\":1},"
                + "{\"time\":" + quarter + ",\"open\":1,\"high\":1,\"low\":1,\"close\":1,\"volume\":1}],"
                + "\"lastAggregateEndTime\":" + (2 * quarter - 1) + "}";
        assertEquals(AggregationPeriod.FIFTEEN_MINUTES, port.decode(listing, request, payload).period());
        String asRequested = payload.replace(String.valueOf(2 * quarter - 1), String.valueOf(quarter + 5 * 60_000L - 1));
        assertEquals(AggregationPeriod.FIVE_MINUTES, port.decode(listing, request, asRequested).period());
        String unclear = payload.replace(String.valueOf(2 * quarter - 1), String.valueOf(quarter));
        assertEquals(AggregationPeriod.FIVE_MINUTES, port.decode(listing, request, unclear).period(), "an end that names no period changes nothing");
        HistoryRequest hourly = new HistoryRequest(LocalDate.of(2026, 12, 1), AggregationPeriod.ONE_HOUR);
        String daily = "{\"aggregates\":[{\"time\":0,\"open\":1,\"high\":1,\"low\":1,\"close\":1,\"volume\":1}],"
                + "\"lastAggregateEndTime\":" + (24 * 3_600_000L - 1) + "}";
        assertEquals(AggregationPeriod.ONE_DAY, port.decode(listing, hourly, daily).period());
    }

    /** Trading hours of 2026-12-28: five minutes asked over five days, 36 quarter-hour candles came, the end was now. */
    @Test void recognisesCoarserCandlesWhileTheMarketIsOpenFromTheirGrid() {
        long quarter = 15 * 60_000L;
        long open = java.time.Instant.parse("2026-12-28T08:00:00Z").toEpochMilli();
        long now = java.time.Instant.parse("2026-12-28T15:22:41Z").toEpochMilli();
        java.util.function.BiFunction<Long, int[], String> list = (step, slots) -> {
            StringBuilder json = new StringBuilder("{\"aggregates\":[");
            for (int i = 0; i < slots.length; i++) {
                json.append(i == 0 ? "" : ",").append("{\"time\":").append(open + slots[i] * step)
                        .append(",\"open\":1,\"high\":2,\"low\":1,\"close\":2,\"volume\":1}");
            }
            return json.append("],\"lastAggregateEndTime\":").append(now).append("}").toString();
        };
        int[] every = java.util.stream.IntStream.range(0, 30).toArray();
        assertEquals(AggregationPeriod.FIFTEEN_MINUTES, port.decode(listing, request, list.apply(quarter, every)).period());
        assertEquals(AggregationPeriod.FIVE_MINUTES, port.decode(listing, request, list.apply(5 * 60_000L, every)).period(),
                "what was asked for stays what it is");
        assertEquals(AggregationPeriod.FIVE_MINUTES, port.decode(listing, request, list.apply(quarter, new int[] {0, 1, 2, 3})).period(),
                "a few candles of a thinly traded instrument prove nothing");
        assertEquals(AggregationPeriod.FIVE_MINUTES,
                port.decode(listing, request, list.apply(5 * 60_000L, new int[] {0, 3, 6, 9, 12, 15, 18, 21, 22})).period(),
                "one candle off the coarser grid and it is the requested period");
        assertEquals(AggregationPeriod.ONE_HOUR, port.decode(listing, request, list.apply(4 * quarter, every)).period());
    }

    @Test void statisticsAndShapesNeverCarryPayloads() {
        assertEquals(0, TbmxConnectionLog.frameKind("17 A {\"last\":1}"));
        assertEquals(1, TbmxConnectionLog.frameKind("17 D =5\t+x"));
        assertEquals(2, TbmxConnectionLog.frameKind("17 C"));
        assertEquals(3, TbmxConnectionLog.frameKind("17 E {}"));
        assertEquals(4, TbmxConnectionLog.frameKind("upd 17 something"));
        assertEquals(-1, TbmxConnectionLog.frameKind("echo 123"));
        assertEquals(-1, TbmxConnectionLog.frameKind("connected"));
        assertEquals("=120 -4 +(9) =33", TbmxTextDelta.shape("=120\t-4\t+26.305,62\t=33"));
        assertEquals("ticker DE0008469008.IX", TbmxLiveSubscription.label("{\"type\":\"ticker\",\"token\":\"-\",\"id\":\"DE0008469008.IX\"}"));
    }
}
