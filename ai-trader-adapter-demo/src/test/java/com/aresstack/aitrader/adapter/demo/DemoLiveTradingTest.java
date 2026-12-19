package com.aresstack.aitrader.adapter.demo;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.livetrading.QuoteRequest;
import com.aresstack.aitrader.domain.livetrading.QuoteResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class DemoLiveTradingTest {
    private final Instant now = Instant.parse("2026-12-19T10:00:00Z");
    private final DemoLiveTrading demo = new DemoLiveTrading(Clock.fixed(now, ZoneOffset.UTC), Duration.ofSeconds(15));
    private final Listing listing = new Listing(new ListingId("DEMO-A.LT"), "DEMO-A", "LT", "LiveTrading", "EUR", BigDecimal.ONE);

    @Test void offersDeterministicQuoteWithSpreadAndValidity() {
        var buy = (QuoteResponse.Offered) demo.requestQuote(request(OrderDraft.Side.BUY, "10")).join();
        var sell = (QuoteResponse.Offered) demo.requestQuote(request(OrderDraft.Side.SELL, "10")).join();
        assertTrue(buy.quote().price().compareTo(sell.quote().price()) > 0);
        assertEquals("EUR", buy.quote().currency());
        assertEquals(now.plusSeconds(15), buy.quote().validUntil());
        assertNotEquals(buy.quote().quoteId(), sell.quote().quoteId());
        assertTrue(demo.capabilities(listing).available());
    }

    @Test void rejectsLargeQuantities() {
        assertInstanceOf(QuoteResponse.Rejected.class, demo.requestQuote(request(OrderDraft.Side.BUY, "5000")).join());
    }

    private QuoteRequest request(OrderDraft.Side side, String quantity) {
        return new QuoteRequest(listing, side, new BigDecimal(quantity), DemoLiveTrading.PARTNER_A, now);
    }
}
