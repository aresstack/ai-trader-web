package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

/**
 * The prices the cards of the page "Heute" share. While a card is on the open page they run: each listing is subscribed
 * once, however many cards want it. Without an open page a price is read once and kept for a moment, which is what an
 * advisor needs who only asks how things stand.
 */
public final class TodayQuotes {
    /** So many readings or subscriptions are started at the same time. */
    private static final int RUNNERS = 6;
    /** After this a listing without a price counts as one that has none. */
    private static final Duration PATIENCE = Duration.ofSeconds(6);
    /** How long a single reading counts. */
    private static final Duration KEEP = Duration.ofSeconds(20);
    /** The pause after a subscription that failed. */
    private static final Duration RETRY = Duration.ofSeconds(45);

    private static final class Line {
        private final Listing listing;
        private MarketDataSnapshot latest;
        private Subscription subscription;
        /** Waits for a runner or is with one. */
        private boolean queued;
        /** A price came, or the word that there is none. */
        private boolean answered;
        private long askedAt;
        private long readAt = Long.MIN_VALUE;
        private long retryAt = Long.MIN_VALUE;

        private Line(Listing listing) {
            this.listing = listing;
        }
    }

    private final MarketOverview market;
    private final Executor worker;
    private final LongSupplier nanos;
    private final Map<ListingId, Line> lines = new LinkedHashMap<>();
    private final Map<String, Set<ListingId>> wanted = new HashMap<>();
    private final Deque<Line> queue = new ArrayDeque<>();
    /** The cards somebody looks at. */
    private final Set<String> watching = new HashSet<>();
    private int runners;
    private boolean online;

    /** @param nanos a clock that never stands still, such as {@code System::nanoTime} */
    public TodayQuotes(MarketOverview market, Executor worker, LongSupplier nanos) {
        this.market = Objects.requireNonNull(market, "market");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.nanos = Objects.requireNonNull(nanos, "nanos");
    }

    /** A card came on the open page or left it: prices run only while somebody looks, and only those a card still wants. */
    public void watched(String owner, boolean open) {
        synchronized (this) {
            if (open) watching.add(owner);
            else if (watching.remove(owner)) wanted.remove(owner);
        }
        arrange();
    }

    /** The connection to the broker came or went. After a loss every price is subscribed anew. */
    public void online(boolean connected) {
        synchronized (this) {
            if (online == connected) return;
            online = connected;
        }
        arrange();
    }

    /**
     * What is known of these listings now; asks for the others and never waits.
     *
     * @param owner a card; its earlier wishes are replaced, so a listing nobody wants any more is let go
     */
    public Map<ListingId, MarketDataSnapshot> want(String owner, Collection<Listing> listings) {
        Set<ListingId> ids = new HashSet<>();
        synchronized (this) {
            for (Listing listing : listings) {
                ids.add(listing.id());
                lines.computeIfAbsent(listing.id(), id -> new Line(listing));
            }
            wanted.put(owner, ids);
        }
        arrange();
        Map<ListingId, MarketDataSnapshot> known = new HashMap<>();
        synchronized (this) {
            for (ListingId id : ids) {
                Line line = lines.get(id);
                if (line != null && line.latest != null) known.put(id, line.latest);
            }
        }
        return known;
    }

    /** Whether one of these listings has given neither a price nor the word that it has none. */
    public synchronized boolean pending(Collection<Listing> listings) {
        long now = nanos.getAsLong();
        return listings.stream().map(listing -> lines.get(listing.id()))
                .anyMatch(line -> line != null && !line.answered && now - line.askedAt < PATIENCE.toNanos());
    }

    /** Opens what is wanted and not open, closes what is open and not wanted. */
    private void arrange() {
        List<Subscription> gone = new ArrayList<>();
        int start = 0;
        synchronized (this) {
            Set<ListingId> all = new HashSet<>();
            wanted.values().forEach(all::addAll);
            boolean run = !watching.isEmpty() && online;
            long now = nanos.getAsLong();
            lines.values().removeIf(line -> {
                boolean keep = all.contains(line.listing.id());
                if ((!keep || !run) && line.subscription != null) {
                    gone.add(line.subscription);
                    line.subscription = null;
                }
                return !keep && !line.queued;
            });
            for (Line line : lines.values()) {
                if (!online || line.queued || !all.contains(line.listing.id())) continue;
                boolean due = run ? line.subscription == null && now >= line.retryAt
                        : line.readAt == Long.MIN_VALUE || now - line.readAt >= KEEP.toNanos();
                if (!due) continue;
                line.queued = true;
                if (line.latest == null) {
                    line.answered = false;
                    line.askedAt = now;
                }
                queue.add(line);
            }
            while (runners < RUNNERS && start < queue.size()) {
                runners++;
                start++;
            }
        }
        for (Subscription subscription : gone) later(() -> close(subscription));
        for (int i = 0; i < start; i++) {
            try {
                worker.execute(this::drain);
            } catch (RuntimeException rejected) {
                synchronized (this) {
                    runners--;
                }
            }
        }
    }

    private void drain() {
        while (true) {
            Line line;
            boolean run;
            synchronized (this) {
                line = queue.poll();
                if (line == null) {
                    runners--;
                    return;
                }
                run = !watching.isEmpty() && online;
            }
            if (run) subscribe(line);
            else read(line);
        }
    }

    private void subscribe(Line line) {
        try {
            Subscription created = market.subscribeMarketData(line.listing, snapshot -> took(line, snapshot), failure -> failed(line));
            boolean late;
            synchronized (this) {
                line.queued = false;
                late = watching.isEmpty() || !online || lines.get(line.listing.id()) != line || line.subscription != null;
                if (!late) line.subscription = created;
            }
            if (late) close(created);
        } catch (UnsupportedOperationException single) {
            // An access without running prices is read again and again instead.
            read(line);
            synchronized (this) {
                line.retryAt = nanos.getAsLong() + KEEP.toNanos();
            }
        } catch (RuntimeException failure) {
            failed(line);
        }
    }

    private void read(Line line) {
        try {
            took(line, market.marketData(line.listing));
        } catch (RuntimeException unavailable) {
            synchronized (this) {
                line.answered = true;
            }
        }
        synchronized (this) {
            line.queued = false;
            line.readAt = nanos.getAsLong();
        }
    }

    private synchronized void took(Line line, MarketDataSnapshot snapshot) {
        if (snapshot != null) line.latest = snapshot;
        line.answered = true;
    }

    private void failed(Line line) {
        Subscription broken;
        synchronized (this) {
            line.queued = false;
            line.answered = true;
            line.retryAt = nanos.getAsLong() + RETRY.toNanos();
            broken = line.subscription;
            line.subscription = null;
        }
        if (broken != null) later(() -> close(broken));
    }

    private void later(Runnable task) {
        try {
            worker.execute(task);
        } catch (RuntimeException rejected) {
            // The program ends; the session closes its streams itself.
        }
    }

    private static void close(Subscription subscription) {
        try {
            subscription.close();
        } catch (RuntimeException gone) {
            // The session is over already.
        }
    }

    /** For tests: how many listings run right now. */
    synchronized int running() {
        return (int) lines.values().stream().filter(line -> line.subscription != null).count();
    }

    // ── Reading a price ────────────────────────────────────────

    /** The last price; the middle between bid and ask when there is none. */
    public static Optional<BigDecimal> price(MarketDataSnapshot snapshot) {
        if (snapshot == null) return Optional.empty();
        Optional<BigDecimal> last = snapshot.last().map(MarketDataSnapshot.Quote::price).filter(TodayQuotes::positive);
        if (last.isPresent()) return last;
        BigDecimal bid = snapshot.bid().map(MarketDataSnapshot.Quote::price).filter(TodayQuotes::positive).orElse(null);
        BigDecimal ask = snapshot.ask().map(MarketDataSnapshot.Quote::price).filter(TodayQuotes::positive).orElse(null);
        if (bid == null || ask == null) return Optional.ofNullable(bid == null ? ask : bid);
        return Optional.of(bid.add(ask).divide(BigDecimal.valueOf(2), Math.max(bid.scale(), ask.scale()) + 1, RoundingMode.HALF_UP));
    }

    /** When the price was made, as far as the broker says. */
    public static Optional<Instant> time(MarketDataSnapshot snapshot) {
        if (snapshot == null) return Optional.empty();
        return snapshot.last().filter(quote -> positive(quote.price())).map(MarketDataSnapshot.Quote::time)
                .or(() -> snapshot.bid().map(MarketDataSnapshot.Quote::time));
    }

    /** The change against the close of the day before in percent. */
    public static OptionalDouble change(MarketDataSnapshot snapshot) {
        BigDecimal price = price(snapshot).orElse(null);
        BigDecimal close = snapshot == null ? null : snapshot.previousClose().filter(TodayQuotes::positive).orElse(null);
        if (price == null || close == null) return OptionalDouble.empty();
        return OptionalDouble.of((price.doubleValue() / close.doubleValue() - 1) * 100);
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }
}
