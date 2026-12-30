package com.aresstack.aitrader.application.today.cards;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TodayQuotesTest {
    private static final String A = "XX000000DE01", B = "XX000000DE02";
    private final TodayMarket market = new TodayMarket("2026-03-04T10:00:00");
    private final TodayQuotes quotes = market.quotes();

    TodayQuotesTest() {
        market.add(A, "Demo Alpha AG", "EUR");
        market.add(B, "Demo Beta AG", "EUR");
        market.price(A, 101, 100, "2026-03-04T09:59:00");
        market.price(B, 49, 50, "2026-03-04T09:59:00");
    }

    private double last(String owner, String isin) {
        return TodayQuotes.price(quotes.want(owner, List.of(market.listings.get(isin))).get(market.listings.get(isin).id())).orElseThrow().doubleValue();
    }

    @Test
    void withoutAnOpenPageAPriceIsReadOnceAndKeptForAMoment() {
        assertEquals(101, last("a", A));
        assertEquals(0, quotes.running());
        market.price(A, 102, 100, "2026-03-04T10:00:00");
        assertEquals(101, last("a", A));
        market.nanos.addAndGet(Duration.ofSeconds(21).toNanos());
        assertEquals(102, last("a", A));
    }

    @Test
    void onTheOpenPageEveryPriceRunsOnceHoweverManyCardsWantIt() {
        quotes.watched("a", true);
        quotes.watched("b", true);
        quotes.want("a", List.of(market.listings.get(A), market.listings.get(B)));
        quotes.want("b", List.of(market.listings.get(A)));
        assertEquals(2, quotes.running());
        market.price(A, 103, 100, "2026-03-04T10:01:00");
        assertEquals(103, last("b", A));
        // The first card leaves the page: only what the other one wants runs on.
        quotes.watched("a", false);
        assertEquals(1, quotes.running());
        quotes.watched("b", false);
        assertEquals(0, quotes.running());
        assertTrue(market.streams.isEmpty());
    }

    @Test
    void afterALostConnectionThePricesRunAnewAndTheLastOnesStay() {
        quotes.watched("a", true);
        assertEquals(101, last("a", A));
        quotes.online(false);
        assertEquals(0, quotes.running());
        assertEquals(101, last("a", A));
        market.price(A, 99, 100, "2026-03-04T10:05:00");
        quotes.online(true);
        assertEquals(1, quotes.running());
        assertEquals(99, last("a", A));
    }

    @Test
    void anAccessWithoutRunningPricesIsReadAgainAndAgain() {
        market.streaming = false;
        quotes.watched("a", true);
        assertEquals(101, last("a", A));
        market.price(A, 104, 100, "2026-03-04T10:01:00");
        market.nanos.addAndGet(Duration.ofSeconds(21).toNanos());
        quotes.want("a", List.of(market.listings.get(A)));
        assertEquals(104, last("a", A));
    }

    @Test
    void aVenueWithoutAPriceIsNotWaitedForForEver() {
        market.prices.clear();
        assertTrue(quotes.want("a", List.of(market.listings.get(A))).isEmpty());
        assertFalse(quotes.pending(List.of(market.listings.get(A))));
    }

    @Test
    void theChangeIsMeasuredAgainstTheCloseBefore() {
        var snapshot = TodayMarket.snapshot(market.listings.get(A), 98, 100, market.now);
        assertEquals(-2, TodayQuotes.change(snapshot).orElseThrow(), 1e-9);
        assertTrue(TodayQuotes.change(TodayMarket.snapshot(market.listings.get(A), 98, 0, market.now)).isEmpty());
        assertTrue(TodayQuotes.change(null).isEmpty());
    }
}
