package com.aresstack.aitrader.application.depth;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.MarketDepthBook;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What is said about an order book besides its picture, and where there is none, with invented numbers. */
class DepthTextTest {
    @Test void withoutAnOrderBookItIsSaidWhosePriceCounts() {
        assertEquals("Kein Orderbuch: Hier gilt allein der Kurs des Emittenten.", DepthText.bookless(true, true, "LT Musterbank"));
        assertEquals("Kein Orderbuch: Hier gilt allein der Kurs von Musterbank.", DepthText.bookless(true, false, "Musterbank"));
        assertEquals("Kein Orderbuch, nur der Kurs dieses Handelsplatzes.", DepthText.bookless(false, true, "Stuttgart"));
        assertEquals("Für diesen Handelsplatz gibt es kein Orderbuch.", DepthText.bookless(false, false, "Tradegate"));
    }

    @Test void aLargeOrderIsNamedWithItsDistance() {
        DepthPicture picture = DepthPicture.of(new MarketDepthBook(new Listing(new ListingId("DEMO.ETR"), "DEMO", "ETR", "Demo Xetra", "EUR", BigDecimal.ONE))
                .apply(new MarketDepthUpdate.Snapshot(List.of(entry(BookSide.BID, "25.10", 400), entry(BookSide.BID, "25.00", 9000)),
                        List.of(entry(BookSide.ASK, "25.20", 8000), entry(BookSide.ASK, "25.45", 300)), "realtime", Instant.parse("2026-01-14T11:00:00Z"))));
        assertEquals("Geld 25,00 €: 9.000 Stück, 0,40 % unter dem besten Geldkurs", DepthText.standsOut(picture.bids().getLast(), picture, "EUR"));
        assertEquals("Brief 25,45 €: 300 Stück, 0,99 % über dem besten Briefkurs", DepthText.standsOut(picture.asks().getLast(), picture, "EUR"));
        assertEquals("Brief 25,20 €: 8.000 Stück", DepthText.standsOut(picture.best(BookSide.ASK).orElseThrow(), picture, "EUR"), "the best price has no distance");
    }

    private static BookEntry entry(BookSide side, String price, int pieces) {
        return BookEntry.priced(side, new BigDecimal(price), BigDecimal.valueOf(pieces));
    }
}
