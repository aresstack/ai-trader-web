package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class ExchangeComparisonTest {
    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
    private final Instrument instrument = new Instrument("SAP", "SAP SE", "Xetra", "EUR");
    private final Listing xetra = listing("SAP.XETR", "XETR", "Xetra", "EUR");
    private final Listing tradegate = listing("SAP.TGAT", "TGAT", "Tradegate", "EUR");
    private final Listing nyse = listing("SAP.NYSE", "NYSE", "New York", "USD");
    private final MutableClock clock = new MutableClock(NOW);
    private final FakeQuotes quotes = new FakeQuotes();

    @Test
    void updatesSeveralListingsAtOnceAndAssignsEachSnapshotToItsVenue() {
        List<ExchangeBoard> boards = new ArrayList<>();
        ExchangeComparison.Session session = comparison(List.of(xetra, tradegate, nyse)).open(instrument, boards::add);

        assertEquals(3, quotes.open.size());
        assertTrue(session.board().rows().stream().allMatch(row -> row.freshness() == Freshness.WAITING));

        quotes.push(tradegate, snapshot(tradegate, "realtime", "99.9", "100.1", NOW));
        quotes.push(xetra, snapshot(xetra, "realtime", "99.8", "100.2", NOW));

        ExchangeBoard board = boards.get(boards.size() - 1);
        assertEquals(new BigDecimal("99.9"), board.row(tradegate.id()).orElseThrow().bid().orElseThrow().price());
        assertEquals(new BigDecimal("99.8"), board.row(xetra.id()).orElseThrow().bid().orElseThrow().price());
        assertEquals(Freshness.WAITING, board.row(nyse.id()).orElseThrow().freshness());
        assertTrue(board.row(nyse.id()).orElseThrow().bid().isEmpty(), "no prices are invented for a silent venue");
        assertEquals(List.of(xetra, tradegate, nyse), board.rows().stream().map(VenueQuote::listing).toList());
    }

    @Test
    void ignoresSnapshotsDeliveredForAnotherListing() {
        ExchangeComparison.Session session = comparison(List.of(xetra, tradegate)).open(instrument, board -> { });
        quotes.callbacks.get(xetra.id()).accept(snapshot(tradegate, "realtime", "1", "2", NOW));
        assertTrue(session.board().row(xetra.id()).orElseThrow().snapshot().isEmpty());
        assertTrue(session.board().row(tradegate.id()).orElseThrow().snapshot().isEmpty());
    }

    @Test
    void marksDelayedQualityAndQuotesOlderThanTheWindow() {
        ExchangeComparison.Session session = comparison(List.of(xetra, tradegate, nyse)).open(instrument, board -> { });
        quotes.push(xetra, snapshot(xetra, "realtime", "99.8", "100.2", NOW.minusSeconds(30)));
        quotes.push(tradegate, snapshot(tradegate, "delayed", "99.7", "100.3", NOW.minus(Duration.ofMinutes(10))));
        quotes.push(nyse, snapshot(nyse, "realtime", "105", "106", NOW.minus(Duration.ofHours(16))));

        ExchangeBoard board = session.board();
        assertEquals(Freshness.CURRENT, board.row(xetra.id()).orElseThrow().freshness());
        assertEquals(Freshness.DELAYED, board.row(tradegate.id()).orElseThrow().freshness());
        assertEquals(Freshness.STALE, board.row(nyse.id()).orElseThrow().freshness());

        quotes.push(tradegate, snapshot(tradegate, "delayed", "99.7", "100.3", NOW.minus(Duration.ofMinutes(16))));
        assertEquals(Freshness.DELAYED, session.board().row(tradegate.id()).orElseThrow().freshness(), "the prices of a delayed venue are never younger than its delay");
        quotes.push(tradegate, snapshot(tradegate, "delayed", "99.7", "100.3", NOW.minus(Duration.ofMinutes(31))));
        assertEquals(Freshness.STALE, session.board().row(tradegate.id()).orElseThrow().freshness(), "but there too they grow old");

        List<ExchangeBoard> later = new ArrayList<>();
        ExchangeComparison.Session observed = comparison(List.of(xetra)).open(instrument, later::add);
        quotes.push(xetra, snapshot(xetra, "realtime", "99.8", "100.2", NOW));
        int published = later.size();
        clock.now = NOW.plus(Duration.ofMinutes(20));
        observed.reevaluate();
        assertEquals(published + 1, later.size(), "time alone turning a quote stale publishes a new board");
        assertEquals(Freshness.STALE, later.get(later.size() - 1).row(xetra.id()).orElseThrow().freshness());
        observed.reevaluate();
        assertEquals(published + 1, later.size(), "nothing changed, nothing published");
    }

    @Test
    void usesReceptionTimeWhenTheVenueSendsNoQuoteTimes() {
        ExchangeComparison.Session session = comparison(List.of(xetra)).open(instrument, board -> { });
        quotes.push(xetra, new MarketDataSnapshot(xetra, "realtime", Optional.empty(),
                Optional.of(new Quote(new BigDecimal("1"), null, null)), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                NOW.minusSeconds(5)));
        VenueQuote row = session.board().row(xetra.id()).orElseThrow();
        assertEquals(Freshness.CURRENT, row.freshness());
        assertTrue(row.quoteTime().isEmpty());
    }

    @Test
    void failingVenueIsMarkedWhileTheOthersKeepRunning() {
        quotes.failOn = tradegate.id();
        ExchangeComparison.Session session = comparison(List.of(xetra, tradegate, nyse)).open(instrument, board -> { });
        assertEquals(2, session.activeSubscriptions());
        VenueQuote failed = session.board().row(tradegate.id()).orElseThrow();
        assertEquals(Freshness.FAILED, failed.freshness());
        assertEquals(Optional.of("Kein Kursrecht"), failed.error());

        quotes.push(xetra, snapshot(xetra, "realtime", "1", "2", NOW));
        quotes.errors.get(nyse.id()).accept(new IllegalStateException("Stream beendet"));
        assertEquals(Freshness.CURRENT, session.board().row(xetra.id()).orElseThrow().freshness());
        assertEquals(Freshness.FAILED, session.board().row(nyse.id()).orElseThrow().freshness());

        quotes.push(nyse, snapshot(nyse, "realtime", "3", "4", NOW));
        assertEquals(Freshness.CURRENT, session.board().row(nyse.id()).orElseThrow().freshness(),
                "a new snapshot clears the error");
    }

    @Test
    void closeEndsEverySubscriptionOnceAndIgnoresLateCallbacks() {
        List<ExchangeBoard> boards = new ArrayList<>();
        ExchangeComparison.Session session = comparison(List.of(xetra, tradegate, nyse)).open(instrument, boards::add);
        quotes.closeFailsOn = xetra.id();
        session.close();
        session.close();

        assertTrue(session.isClosed());
        assertEquals(0, session.activeSubscriptions());
        assertEquals(Map.of(xetra.id(), 1, tradegate.id(), 1, nyse.id(), 1), quotes.closed,
                "a failing unsubscribe does not keep the other venues open");
        int published = boards.size();
        quotes.callbacks.get(tradegate.id()).accept(snapshot(tradegate, "realtime", "1", "2", NOW));
        quotes.errors.get(nyse.id()).accept(new IllegalStateException("late"));
        assertEquals(published, boards.size());
    }

    @Test
    void switchingInstrumentsReleasesThePreviousVenuesBeforeTheNextOnesRun() {
        ExchangeComparison comparison = comparison(List.of(xetra, tradegate));
        ExchangeComparison.Session first = comparison.open(instrument, board -> { });
        first.close();
        ExchangeComparison.Session second = comparison.open(instrument, board -> { });
        assertEquals(Map.of(xetra.id(), 1, tradegate.id(), 1), quotes.closed);
        assertEquals(2, second.activeSubscriptions());
        quotes.push(xetra, snapshot(xetra, "realtime", "1", "2", NOW));
        assertEquals(Freshness.CURRENT, second.board().row(xetra.id()).orElseThrow().freshness());
        assertTrue(first.board().row(xetra.id()).orElseThrow().snapshot().isEmpty());
    }

    @Test
    void listingsOfOtherInstrumentsAndDuplicatesAreLeftOut() {
        Listing foreign = new Listing(new ListingId("BMW.XETR"), "BMW", "XETR", "Xetra", "EUR", BigDecimal.ONE);
        ExchangeComparison.Session session = comparison(List.of(xetra, foreign, xetra)).open(instrument, board -> { });
        assertEquals(List.of(xetra), session.board().rows().stream().map(VenueQuote::listing).toList());
        assertEquals(1, quotes.open.size());
    }

    private ExchangeComparison comparison(List<Listing> listings) {
        return new ExchangeComparison(ignored -> listings, quotes, clock, Duration.ofMinutes(15));
    }

    static Listing listing(String id, String exchange, String venue, String currency) {
        return new Listing(new ListingId(id), "SAP", exchange, venue, currency, BigDecimal.ONE);
    }

    static MarketDataSnapshot snapshot(Listing listing, String quality, String bid, String ask, Instant time) {
        return new MarketDataSnapshot(listing, quality,
                Optional.of(new Quote(new BigDecimal(bid), BigDecimal.TEN, time)),
                Optional.of(new Quote(new BigDecimal(bid), new BigDecimal("500"), time)),
                Optional.of(new Quote(new BigDecimal(ask), new BigDecimal("300"), time)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), time);
    }

    private static final class FakeQuotes implements ExchangeComparison.QuoteSource {
        final List<ListingId> open = new ArrayList<>();
        final Map<ListingId, Consumer<MarketDataSnapshot>> callbacks = new HashMap<>();
        final Map<ListingId, Consumer<Throwable>> errors = new HashMap<>();
        final Map<ListingId, Integer> closed = new HashMap<>();
        ListingId failOn;
        ListingId closeFailsOn;

        @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot,
                                                Consumer<Throwable> onError) {
            if (listing.id().equals(failOn)) throw new IllegalStateException("Kein Kursrecht");
            open.add(listing.id());
            callbacks.put(listing.id(), onSnapshot);
            errors.put(listing.id(), onError);
            return () -> {
                closed.merge(listing.id(), 1, Integer::sum);
                if (listing.id().equals(closeFailsOn)) throw new IllegalStateException("unsubscribe failed");
            };
        }

        void push(Listing listing, MarketDataSnapshot snapshot) {
            callbacks.get(listing.id()).accept(snapshot);
        }
    }

    private static final class MutableClock extends Clock {
        Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }
}
