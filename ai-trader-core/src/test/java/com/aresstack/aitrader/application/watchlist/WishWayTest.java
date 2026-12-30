package com.aresstack.aitrader.application.watchlist;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.d;
import static com.aresstack.aitrader.application.watchlist.Watching.price;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WishWayTest {
    private static final Instant LAST_WEEK = EVENING.minusDays(7).toInstant();

    private static WishWay way(String last, String wish, String from, String currency) {
        WishPrice wanted = new WishPrice(Watching.ISIN, "Demo Corp", d(wish), currency, d(from), LAST_WEEK);
        return Watched.of(Watching.ENTRY, last == null ? null : price(last, "100")).noted(new Personal("", wanted, false)).wish().orElseThrow();
    }

    @Test void theWayIsSaidAsAFigureAndInWords() {
        assertEquals("−8,3 %", way("42", "38.5", "45", "USD").brief());
        assertEquals("8,3 % tiefer", way("42", "38.5", "45", "USD").words());
        assertEquals("+5,0 %", way("100", "105", "99", "USD").brief());
        assertEquals("5,0 % höher", way("100", "105", "99", "USD").words());
        assertEquals("fast erreicht", way("100", "99.98", "110", "USD").words());
        assertEquals("erreicht", way("38", "38.5", "45", "USD").words());
        assertEquals("erreicht", way("38", "38.5", "45", "USD").brief());
        assertEquals("", way("42", "38.5", "45", "EUR").words(), "a price in dollars says nothing about one in euros");
        assertEquals("", way(null, "38.5", "45", "USD").brief());
    }

    @Test void theNearestComesFirstAndAnUnknownWayLast() {
        List<WishWay> all = new ArrayList<>(List.of(way(null, "38.5", "45", "USD"), way("42", "38.5", "45", "USD"), way("100", "105", "99", "USD"), way("38", "38.5", "45", "USD")));
        all.sort(QuoteColumn::compare);
        assertEquals(List.of("erreicht", "+5,0 %", "−8,3 %", ""), all.stream().map(WishWay::brief).toList());
    }
}
