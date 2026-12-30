package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How old a price may be before it counts as outdated: at once at a venue in real time, later at one that hands out its prices late. */
class QuoteReadingTest {
    private static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");
    private static final Listing VENUE = new Listing(new ListingId("DEMO-A.DEMO-FRA"), "DEMO-A", "DEMO-FRA", "Demo Frankfurt", "EUR", BigDecimal.ONE);

    private final QuoteReading real = new QuoteReading("Test", Clock.fixed(NOW, ZoneOffset.UTC), null, null);
    private final QuoteReading demo = new QuoteReading("Demo", Clock.fixed(NOW, ZoneOffset.UTC), null, DataQuality.FIXTURE);

    @Test void aDelayedVenueIsDelayedAndNotOutdated() {
        for (QuoteReading reading : new QuoteReading[]{real, demo}) {
            QuoteSnapshot quote = reading.of(sent("delayed", Duration.ofMinutes(16)), true);
            assertEquals(DataQuality.DELAYED, quote.bid().quality());
            assertEquals(DataQuality.DELAYED, quote.askSize().quality());
            assertTrue(quote.tradable());
        }
        assertEquals(DataQuality.DELAYED, real.of(sent("something new", Duration.ofMinutes(16)), true).bid().quality(), "an unknown marker counts as delayed");
    }

    @Test void aDelayedVenueWithoutNewPricesBecomesOutdatedToo() {
        QuoteSnapshot quote = real.of(sent("delayed", Duration.ofMinutes(21)), true);
        assertEquals(DataQuality.STALE, quote.bid().quality());
        assertEquals("Kurszeit älter als 20 Minuten.", quote.bid().note());
        assertFalse(quote.tradable());
    }

    @Test void inRealTimeAPriceIsOutdatedAfterFiveMinutes() {
        assertEquals(DataQuality.LIVE, real.of(sent("realtime", Duration.ofMinutes(5)), true).ask().quality());
        QuoteSnapshot quote = real.of(sent("realtime", Duration.ofMinutes(6)), true);
        assertEquals(DataQuality.STALE, quote.ask().quality());
        assertEquals("Kurszeit älter als 5 Minuten.", quote.ask().note());
        assertEquals(DataQuality.LIVE, quote.last().quality(), "the last trade does not age by itself");
    }

    @Test void aBrokenStreamIsOutdatedAtOnce() {
        assertEquals(DataQuality.STALE, real.of(sent("delayed", Duration.ofMinutes(1)), false).bid().quality());
        assertEquals(DataQuality.STALE, real.of(sent("realtime", Duration.ZERO), false).last().quality());
    }

    private static MarketDataSnapshot sent(String quality, Duration age) {
        Optional<MarketDataSnapshot.Quote> quote = Optional.of(new MarketDataSnapshot.Quote(new BigDecimal("100"), new BigDecimal("50"), NOW.minus(age)));
        return new MarketDataSnapshot(VENUE, quality, quote, quote, quote, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NOW);
    }
}
