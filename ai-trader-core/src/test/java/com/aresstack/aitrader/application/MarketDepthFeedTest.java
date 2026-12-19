package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.DepthStatus;
import com.aresstack.aitrader.domain.depth.MarketDepth;
import com.aresstack.aitrader.domain.depth.MarketDepthChange;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class MarketDepthFeedTest {
    private static final Instant T0 = Instant.parse("2026-01-05T09:00:00Z");
    private final Listing first = new Listing(new ListingId("SYNTH.A"), "SYNTH", "A", "A", "EUR", null);
    private final Listing second = new Listing(new ListingId("SYNTH.B"), "SYNTH", "B", "B", "EUR", null);
    private final FakePort port = new FakePort();
    private final List<MarketDepth> views = new ArrayList<>();
    private final List<Throwable> errors = new ArrayList<>();

    private static MarketDepthUpdate.Snapshot snapshot(String bidPrice) {
        return new MarketDepthUpdate.Snapshot(
                List.of(BookEntry.priced(BookSide.BID, new BigDecimal(bidPrice), BigDecimal.ONE)), List.of(), "realtime", T0);
    }

    @Test void deliversNormalisedViewsAndRequestsLevels() {
        MarketDepthFeed.subscribe(port, first, 10, views::add, errors::add);
        assertEquals(10, port.levels);
        port.updates.accept(snapshot("10"));
        assertEquals(DepthStatus.AVAILABLE, views.getLast().status());
        assertEquals(first, views.getLast().listing());
        assertEquals(1, views.getLast().bids().size());
    }

    @Test void feedLossDiscardsBookAndIgnoresLaterUpdates() {
        MarketDepthFeed.subscribe(port, first, 10, views::add, errors::add);
        port.updates.accept(snapshot("10"));
        port.errors.accept(new IllegalStateException("lost"));
        assertEquals(DepthStatus.INTERRUPTED, views.getLast().status());
        assertEquals(0, views.getLast().levels());
        assertEquals(1, errors.size());
        port.updates.accept(snapshot("11"));
        assertEquals(DepthStatus.INTERRUPTED, views.getLast().status());
    }

    @Test void inconsistentChangeIsReportedAsInterruption() {
        MarketDepthFeed.subscribe(port, first, 10, views::add, errors::add);
        port.updates.accept(new MarketDepthUpdate.Changes(List.of(new MarketDepthChange.Clear(BookSide.BID)), T0));
        assertEquals(DepthStatus.INTERRUPTED, views.getLast().status());
        assertInstanceOf(IllegalStateException.class, errors.getFirst());
    }

    @Test void listingChangeStartsWithAFreshBookAndClosedFeedsStaySilent() {
        Subscription subscription = MarketDepthFeed.subscribe(port, first, 10, views::add, errors::add);
        Consumer<MarketDepthUpdate> stale = port.updates;
        stale.accept(snapshot("10"));
        subscription.close();
        assertTrue(port.closed);
        MarketDepthFeed.subscribe(port, second, 10, views::add, errors::add);
        stale.accept(snapshot("99"));
        assertEquals(1, views.size());
        port.updates.accept(new MarketDepthUpdate.Changes(List.of(
                new MarketDepthChange.Upsert(BookEntry.priced(BookSide.ASK, BigDecimal.TEN, BigDecimal.ONE))), T0));
        // No snapshot for the second listing yet: the first listing's lines never leak into it.
        assertEquals(second, views.getLast().listing());
        assertEquals(DepthStatus.INTERRUPTED, views.getLast().status());
    }

    @Test void rejectsInvalidLevels() {
        assertThrows(IllegalArgumentException.class,
                () -> MarketDepthFeed.subscribe(port, first, 0, views::add, errors::add));
    }

    @Test void portsWithoutDepthSayUnsupported() {
        MarketDataPort plain = listing -> { throw new UnsupportedOperationException(); };
        assertThrows(UnsupportedOperationException.class,
                () -> MarketDepthFeed.subscribe(plain, first, 10, views::add, errors::add));
    }

    private static final class FakePort implements MarketDataPort {
        private Consumer<MarketDepthUpdate> updates;
        private Consumer<Throwable> errors;
        private int levels;
        private boolean closed;

        @Override public MarketDataSnapshot load(Listing listing) {
            throw new UnsupportedOperationException();
        }

        @Override public Subscription subscribeDepth(Listing listing, int levels, Consumer<MarketDepthUpdate> onUpdate,
                                                     Consumer<Throwable> onError) {
            this.updates = onUpdate;
            this.errors = onError;
            this.levels = levels;
            this.closed = false;
            return () -> closed = true;
        }
    }
}
