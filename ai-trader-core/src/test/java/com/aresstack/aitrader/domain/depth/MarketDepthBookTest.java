package com.aresstack.aitrader.domain.depth;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class MarketDepthBookTest {
    private static final Instant T0 = Instant.parse("2026-01-05T09:00:00Z");
    private final Listing listing = new Listing(new ListingId("SYNTH.TEST"), "SYNTH", "TEST", "Test", "EUR", null);

    private static BookEntry bid(String price, String size) {
        return BookEntry.priced(BookSide.BID, new BigDecimal(price), new BigDecimal(size));
    }

    private static BookEntry ask(String price, String size) {
        return BookEntry.priced(BookSide.ASK, new BigDecimal(price), new BigDecimal(size));
    }

    private static List<String> prices(List<DepthRow> rows) {
        return rows.stream().map(row -> row.entry().price().map(BigDecimal::toPlainString).orElse("-")).toList();
    }

    private MarketDepthUpdate.Snapshot snapshot(List<BookEntry> bids, List<BookEntry> asks) {
        return new MarketDepthUpdate.Snapshot(bids, asks, "realtime", T0);
    }

    @Test void startsPendingWithoutLines() {
        MarketDepth view = new MarketDepthBook(listing).view();
        assertEquals(DepthStatus.PENDING, view.status());
        assertEquals(0, view.levels());
    }

    @Test void snapshotSortsBothSidesOfDifferentLength() {
        MarketDepthBook book = new MarketDepthBook(listing);
        MarketDepth view = book.apply(snapshot(List.of(bid("9.98", "1"), bid("10.00", "2"), bid("9.99", "3")),
                List.of(ask("10.02", "4"))));
        assertEquals(DepthStatus.AVAILABLE, view.status());
        assertEquals(List.of("10.00", "9.99", "9.98"), prices(view.bids()));
        assertEquals(List.of("10.02"), prices(view.asks()));
        assertEquals(3, view.levels());
        assertEquals(0, new BigDecimal("6").compareTo(view.bids().get(2).cumulativeSize()));
        assertEquals(Optional.of(T0), view.receivedAt());
    }

    @Test void newSnapshotDeletesLinesItNoLongerContains() {
        MarketDepthBook book = new MarketDepthBook(listing);
        book.apply(snapshot(List.of(bid("10", "1"), bid("9", "1")), List.of(ask("11", "1"), ask("12", "1"))));
        MarketDepth view = book.apply(snapshot(List.of(bid("9", "5")), List.of()));
        assertEquals(List.of("9"), prices(view.bids()));
        assertTrue(view.asks().isEmpty());
        assertEquals(DepthStatus.AVAILABLE, view.status());
    }

    @Test void changesUpsertRemoveAndClear() {
        MarketDepthBook book = new MarketDepthBook(listing);
        book.apply(snapshot(List.of(bid("10", "1"), bid("9", "1")), List.of(ask("11", "1"), ask("12", "1"))));
        MarketDepth view = book.apply(new MarketDepthUpdate.Changes(List.of(
                new MarketDepthChange.Upsert(bid("10.00", "7")),
                new MarketDepthChange.Upsert(bid("9.5", "2")),
                new MarketDepthChange.Remove(ask("11", "0").key()),
                new MarketDepthChange.Remove(ask("99", "0").key())), T0.plusSeconds(1)));
        assertEquals(List.of("10.00", "9.5", "9"), prices(view.bids()));
        assertEquals(0, new BigDecimal("7").compareTo(view.bids().get(0).entry().size()));
        assertEquals(List.of("12"), prices(view.asks()));
        assertEquals(Optional.of(T0.plusSeconds(1)), view.receivedAt());
        view = book.apply(new MarketDepthUpdate.Changes(List.of(new MarketDepthChange.Clear(BookSide.BID)), T0));
        assertTrue(view.bids().isEmpty());
        assertEquals(1, view.asks().size());
    }

    @Test void rejectsChangesWithoutSnapshot() {
        MarketDepthBook book = new MarketDepthBook(listing);
        assertThrows(IllegalStateException.class, () -> book.apply(new MarketDepthUpdate.Changes(
                List.of(new MarketDepthChange.Upsert(bid("1", "1"))), T0)));
    }

    @Test void interruptionDiscardsLinesAndBlocksChangesUntilNextSnapshot() {
        MarketDepthBook book = new MarketDepthBook(listing);
        book.apply(snapshot(List.of(bid("10", "1")), List.of(ask("11", "1"))));
        MarketDepth view = book.interrupt();
        assertEquals(DepthStatus.INTERRUPTED, view.status());
        assertEquals(0, view.levels());
        assertThrows(IllegalStateException.class, () -> book.apply(new MarketDepthUpdate.Changes(
                List.of(new MarketDepthChange.Upsert(bid("10", "2"))), T0)));
        view = book.apply(snapshot(List.of(bid("8", "1")), List.of()));
        assertEquals(List.of("8"), prices(view.bids()));
    }

    @Test void notProvidedIsNotLevelTwo() {
        MarketDepthBook book = new MarketDepthBook(listing);
        book.apply(snapshot(List.of(bid("10", "1")), List.of()));
        MarketDepth view = book.apply(new MarketDepthUpdate.NotProvided("delayed", T0));
        assertEquals(DepthStatus.NOT_PROVIDED, view.status());
        assertEquals(0, view.levels());
        assertEquals("delayed", view.quality());
    }

    @Test void rejectsLinesOfTheWrongSide() {
        MarketDepthBook book = new MarketDepthBook(listing);
        assertThrows(IllegalArgumentException.class, () -> book.apply(snapshot(List.of(ask("1", "1")), List.of())));
    }
}
