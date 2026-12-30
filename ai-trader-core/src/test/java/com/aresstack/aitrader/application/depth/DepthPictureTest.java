package com.aresstack.aitrader.application.depth;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.MarketDepth;
import com.aresstack.aitrader.domain.depth.MarketDepthBook;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

/** The order book as steps, what an order would meet in it, and how that is said, with invented numbers. */
class DepthPictureTest {
    private static final Instant NOON = Instant.parse("2026-01-14T11:00:00Z");
    private static final Listing LISTING = new Listing(new ListingId("DEMO.ETR"), "DEMO", "ETR", "Demo Xetra", "EUR", BigDecimal.ONE);

    private static BookEntry entry(BookSide side, String price, int size, int orders, Instant time) {
        return new BookEntry(side, price == null ? Optional.empty() : Optional.of(new BigDecimal(price)), BigDecimal.valueOf(size), Optional.ofNullable(time),
                Optional.empty(), orders == 0 ? OptionalInt.empty() : OptionalInt.of(orders));
    }

    private static BookEntry bid(String price, int size) {
        return entry(BookSide.BID, price, size, 0, null);
    }

    private static BookEntry ask(String price, int size) {
        return entry(BookSide.ASK, price, size, 0, null);
    }

    private static DepthPicture picture(List<BookEntry> bids, List<BookEntry> asks) {
        return DepthPicture.of(new MarketDepthBook(LISTING).apply(new MarketDepthUpdate.Snapshot(bids, asks, "realtime", NOON)));
    }

    /** 1,250 pieces are offered: 300 at the best price, then 450, then 500. */
    private static DepthPicture book() {
        return picture(List.of(bid("25.13", 400), bid("25.12", 300), bid("25.10", 2400)), List.of(ask("25.15", 300), ask("25.17", 450), ask("25.20", 500)));
    }

    @Test void linesOfOnePriceAreOneStepAndEmptyOnesAreNone() {
        DepthPicture picture = picture(List.of(entry(BookSide.BID, "25.10", 200, 2, NOON.minusSeconds(60)), entry(BookSide.BID, "25.100", 300, 3, NOON),
                bid("25.05", 0), bid("25.00", 100), bid(null, 50)), List.of());
        assertEquals(List.of(Optional.empty(), Optional.of(new BigDecimal("25.10")), Optional.of(new BigDecimal("25.00"))),
                picture.bids().stream().map(step -> step.price().map(price -> price.setScale(2))).toList());
        DepthPicture.Step best = picture.best(BookSide.BID).orElseThrow();
        assertEquals(new BigDecimal(500), best.size());
        assertEquals(new BigDecimal(550), best.sum(), "orders without a limit are served first");
        assertEquals(OptionalInt.of(5), best.orders());
        assertEquals(Optional.of(NOON), best.time());
        assertEquals(1, best.share());
        assertEquals(0.2, picture.bids().getLast().share(), 1e-6);
        assertTrue(picture.bids().getLast().orders().isEmpty());
        assertTrue(picture.gap().isEmpty());
        assertTrue(picture.demand().isEmpty(), "nobody sells: there is nothing to weigh the buyers against");
        assertTrue(DepthPicture.of(MarketDepth.pending(LISTING)).isEmpty());
    }

    @Test void aLargeOrderStandsOutFromTheUsualOnes() {
        DepthPicture picture = book();
        assertEquals(List.of(false, false, true), picture.bids().stream().map(DepthPicture.Step::large).toList());
        assertTrue(picture.asks().stream().noneMatch(DepthPicture.Step::large));
        assertEquals(Optional.of(new BigDecimal("0.02")), picture.gap());
        assertEquals(3100.0 / 4350, picture.demand().orElseThrow(), 1e-9);
        assertEquals("Käufer 71 %", DepthText.demand(picture.demand().orElseThrow()));
        assertEquals("Verkäufer 60 %", DepthText.demand(0.4));
        // Among a handful of steps nobody can tell what is usual.
        assertTrue(picture(List.of(bid("25.13", 100), bid("25.12", 9000)), List.of(ask("25.15", 100))).bids().stream().noneMatch(DepthPicture.Step::large));
    }

    @Test void crossedPricesBeforeAnAuctionHaveNoSpread() {
        assertTrue(picture(List.of(bid("25.20", 100)), List.of(ask("25.10", 100))).gap().isEmpty());
        assertEquals(0, picture(List.of(bid("25.20", 100)), List.of(ask("25.20", 100))).gap().orElseThrow().signum());
    }

    @Test void anOrderTakesOneStepAfterTheOther() {
        assertEquals("80 Stück zum besten Preis, 25,15 €.", say(Side.BUY, 80));
        assertEquals("300 Stück zum besten Preis, 25,13 €.", say(Side.SELL, 300));
        DepthFill fill = DepthFill.of(book(), Side.BUY, BigDecimal.valueOf(1000));
        assertTrue(fill.complete());
        assertEquals(Optional.of(new BigDecimal("25.20")), fill.last());
        // 300 at 25.15, 450 at 25.17, 250 at 25.20
        assertEquals(25.1715, fill.average().orElseThrow().doubleValue(), 1e-9);
        assertEquals("1.000 Stück im Schnitt zu 25,17 €, 2,2 Cent über dem besten Preis.", say(Side.BUY, 1000));
        // 400 at 25.13, 300 at 25.12, 300 at 25.10
        assertEquals("1.000 Stück im Schnitt zu 25,12 €, 1,2 Cent unter dem besten Preis.", say(Side.SELL, 1000));
        assertEquals("Angeboten werden nur 1.250 Stück, im Schnitt zu 25,18 €.", say(Side.BUY, 2000));
        assertEquals("Gesucht werden nur 3.100 Stück, im Schnitt zu 25,11 €.", say(Side.SELL, 5000));
    }

    @Test void withoutAnotherSideNobodyTrades() {
        DepthPicture buyers = picture(List.of(bid("0.35", 100)), List.of(ask(null, 700)));
        DepthFill fill = DepthFill.of(buyers, Side.BUY, BigDecimal.TEN);
        assertFalse(fill.complete());
        assertEquals(0, fill.filled().signum());
        assertEquals("Gerade bietet hier niemand etwas an.", DepthText.order(fill, "EUR"));
        assertEquals("Gerade will hier niemand kaufen.", DepthText.order(DepthFill.of(picture(List.of(), List.of(ask("1", 5))), Side.SELL, BigDecimal.ONE), "EUR"));
        assertEquals("10 Stück zum besten Preis, 0,35 €.", DepthText.order(DepthFill.of(buyers, Side.SELL, BigDecimal.TEN), "EUR"));
    }

    @Test void whereOnlyOneHouseQuotesItsPriceCountsForItsPieces() {
        Optional<Quote> ask = Optional.of(new Quote(new BigDecimal("3.84"), new BigDecimal(10_000), NOON));
        assertEquals("520 Stück kosten 1.996,80 €, ohne Gebühr.", DepthText.quoted(Side.BUY, BigDecimal.valueOf(520), ask, "EUR"));
        assertEquals("520 Stück bringen 1.996,80 €, ohne Gebühr.", DepthText.quoted(Side.SELL, BigDecimal.valueOf(520), ask, ""));
        assertEquals("Der Preis gilt nur für 10.000 Stück.", DepthText.quoted(Side.BUY, BigDecimal.valueOf(12_000), ask, "EUR"));
        assertEquals("Gerade kannst du hier nicht kaufen.", DepthText.quoted(Side.BUY, BigDecimal.ONE, Optional.empty(), "EUR"));
        assertEquals("Gerade kannst du hier nicht verkaufen.", DepthText.quoted(Side.SELL, BigDecimal.ONE, Optional.of(new Quote(BigDecimal.ZERO, BigDecimal.TEN, NOON)), "EUR"));
        assertEquals("Wer 520 Stück kauft und sofort wieder verkauft, verliert 15,60 € durch die Spanne.", DepthText.lost(BigDecimal.valueOf(520), new BigDecimal("0.03"), "EUR"));
    }

    @Test void aStepIsReadOut() {
        DepthPicture picture = picture(List.of(entry(BookSide.BID, "25.13", 400, 1, NOON), entry(BookSide.BID, "25.12", 1300, 12, NOON)), List.of(ask(null, 80)));
        assertEquals("Geld 25,13 €: 400 Stück, 1 Auftrag", DepthText.step(picture.bids().getFirst(), "EUR"));
        assertEquals("Brief ohne Limit: 80 Stück", DepthText.step(picture.asks().getFirst(), "EUR"));
        assertEquals("Bis hier 1.700 Stück, im Schnitt 25,12 USD", DepthText.upTo(picture.bids().getLast(), "USD"));
        assertTrue(DepthText.step(book().bids().getLast(), "EUR").endsWith("2.400 Stück, auffällig groß"));
        assertEquals("Bis hier 80 Stück", DepthText.upTo(picture.asks().getFirst(), "EUR"));
    }

    private static String say(Side side, int quantity) {
        return DepthText.order(DepthFill.of(book(), side, BigDecimal.valueOf(quantity)), "EUR");
    }
}
