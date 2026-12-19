package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Compare all listings of one instrument side by side (the former "Alle Börsenplätze" view).
 *
 * <p>Every listing gets its own ticker subscription through the market data port, which shares
 * streams with other windows showing the same listing. A failing venue is marked and does not
 * stop the others. Nothing is interpolated: a venue without data stays empty.
 */
public final class ExchangeComparison {
    /** Default window after which a venue without a newer quote counts as stale. */
    public static final Duration DEFAULT_STALE_AFTER = Duration.ofMinutes(15);

    /** Live quotes of one listing; the market data port or {@code MarketOverview::subscribeMarketData}. */
    @FunctionalInterface
    public interface QuoteSource {
        Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError);
    }

    private final ListingPort listings;
    private final QuoteSource quotes;
    private final Clock clock;
    private final Duration staleAfter;

    public ExchangeComparison(ListingPort listings, QuoteSource quotes) {
        this(listings, quotes, Clock.systemUTC(), DEFAULT_STALE_AFTER);
    }

    public ExchangeComparison(ListingPort listings, QuoteSource quotes, Clock clock, Duration staleAfter) {
        this.listings = Objects.requireNonNull(listings, "listings");
        this.quotes = Objects.requireNonNull(quotes, "quotes");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.staleAfter = Objects.requireNonNull(staleAfter, "staleAfter");
        if (staleAfter.isNegative() || staleAfter.isZero()) throw new IllegalArgumentException("staleAfter must be positive.");
    }

    /**
     * Resolve the listings and subscribe each one. Blocking; call it off the UI thread. The
     * consumer receives a new board after every change, on the thread that delivered the change;
     * it must return quickly, e.g. by handing the board to the UI thread.
     */
    public Session open(Instrument instrument, Consumer<ExchangeBoard> onBoard) {
        Objects.requireNonNull(instrument, "instrument");
        Objects.requireNonNull(onBoard, "onBoard");
        List<Listing> found = List.copyOf(listings.findListings(instrument));
        Session session = new Session(instrument, found, onBoard);
        session.start();
        return session;
    }

    /** One running comparison; closing it ends every venue subscription it opened. */
    public final class Session implements Subscription {
        private final Instrument instrument;
        private final Consumer<ExchangeBoard> onBoard;
        private final Map<ListingId, VenueQuote> rows = new LinkedHashMap<>();
        private final List<Subscription> subscriptions = new ArrayList<>();
        private boolean closed;

        private Session(Instrument instrument, List<Listing> found, Consumer<ExchangeBoard> onBoard) {
            this.instrument = instrument;
            this.onBoard = onBoard;
            for (Listing listing : found) {
                if (listing.instrumentId().equals(instrument.id())) rows.putIfAbsent(listing.id(), VenueQuote.waiting(listing));
            }
        }

        private void start() {
            publish();
            for (VenueQuote row : List.copyOf(rows.values())) {
                Listing listing = row.listing();
                try {
                    Subscription created = quotes.subscribe(listing,
                            snapshot -> accept(listing, snapshot), failure -> fail(listing, failure));
                    boolean keep;
                    synchronized (this) {
                        keep = !closed;
                        if (keep) subscriptions.add(created);
                    }
                    if (!keep) closeQuietly(created);
                } catch (RuntimeException failure) {
                    fail(listing, failure);
                }
            }
        }

        public Instrument instrument() {
            return instrument;
        }

        /** Current state with freshness evaluated now. */
        public synchronized ExchangeBoard board() {
            List<VenueQuote> evaluated = new ArrayList<>();
            var now = clock.instant();
            for (VenueQuote row : rows.values()) evaluated.add(row.at(now, staleAfter));
            return new ExchangeBoard(instrument, evaluated, now);
        }

        /** Publish again when time alone changed a venue's freshness, e.g. from a UI timer. */
        public void reevaluate() {
            boolean changed;
            synchronized (this) {
                if (closed) return;
                var now = clock.instant();
                changed = false;
                for (Map.Entry<ListingId, VenueQuote> entry : rows.entrySet()) {
                    VenueQuote updated = entry.getValue().at(now, staleAfter);
                    if (updated.freshness() != entry.getValue().freshness()) {
                        entry.setValue(updated);
                        changed = true;
                    }
                }
            }
            if (changed) publish();
        }

        private void accept(Listing listing, MarketDataSnapshot snapshot) {
            // Assign by the subscribed listing; a snapshot for another listing is a provider error.
            if (snapshot == null || !snapshot.listing().id().equals(listing.id())) return;
            synchronized (this) {
                if (closed || !rows.containsKey(listing.id())) return;
                rows.put(listing.id(), new VenueQuote(listing, Optional.of(snapshot), Freshness.WAITING, Optional.empty())
                        .at(clock.instant(), staleAfter));
            }
            publish();
        }

        private void fail(Listing listing, Throwable failure) {
            synchronized (this) {
                if (closed || !rows.containsKey(listing.id())) return;
                VenueQuote previous = rows.get(listing.id());
                String message = failure == null || failure.getMessage() == null || failure.getMessage().isBlank()
                        ? "Kursabonnement fehlgeschlagen." : failure.getMessage();
                // Keep the last delivered snapshot visible, marked as failed: it will not update any more.
                rows.put(listing.id(), new VenueQuote(listing, previous.snapshot(), Freshness.FAILED, Optional.of(message)));
            }
            publish();
        }

        /** Delivered under the session lock so boards arrive in order; consumers only hand them on. */
        private synchronized void publish() {
            if (closed) return;
            onBoard.accept(new ExchangeBoard(instrument, List.copyOf(rows.values()), clock.instant()));
        }

        public synchronized boolean isClosed() {
            return closed;
        }

        /** Number of venue subscriptions currently held. */
        public synchronized int activeSubscriptions() {
            return subscriptions.size();
        }

        @Override public void close() {
            List<Subscription> toClose;
            synchronized (this) {
                if (closed) return;
                closed = true;
                toClose = List.copyOf(subscriptions);
                subscriptions.clear();
            }
            toClose.forEach(ExchangeComparison::closeQuietly);
        }
    }

    private static void closeQuietly(Subscription subscription) {
        try {
            subscription.close();
        } catch (RuntimeException ignored) {
            // One venue failing to unsubscribe must not keep the others open.
        }
    }
}
