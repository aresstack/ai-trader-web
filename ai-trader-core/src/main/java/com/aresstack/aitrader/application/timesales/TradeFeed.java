package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * The trades of a venue for a window that is open for hours. One question is not always enough:
 * <ul>
 * <li>Where nothing has been traded yet, it asks again further back, so that a warrant shows its last trades instead of an
 * empty list.</li>
 * <li>A provider cuts a long list off, and it may be the new end that is missing. The quote of the venue tells when the last
 * trade was; see {@link #traded}. If the list does not reach it, only the newest part is asked for.</li>
 * </ul>
 * Thread-safe; the listeners are called on the threads of the provider.
 */
public final class TradeFeed implements Subscription {
    /** A list may lag behind the quote for a while, where the provider sends it only now and then. */
    private static final Duration LAG = Duration.ofMinutes(3);

    private final TickHistoryPort ticks;
    private final Listing listing;
    private final int limit;
    private final Deque<Instant> earlier;
    private final Executor worker;
    private final Consumer<TickHistorySnapshot> onSnapshot;
    private final Consumer<Throwable> onError;
    private Subscription running;
    private TickHistorySnapshot latest;
    private Instant start, lastTrade;
    private long asked;
    private boolean closed;

    /** @param starts from when on to ask; the later ones, each further back, are for the case that nothing has happened since */
    TradeFeed(TickHistoryPort ticks, Listing listing, List<Instant> starts, int limit, Executor worker,
              Consumer<TickHistorySnapshot> onSnapshot, Consumer<Throwable> onError) {
        this.ticks = ticks;
        this.listing = listing;
        this.limit = limit;
        this.worker = worker;
        this.onSnapshot = onSnapshot;
        this.onError = onError;
        earlier = new ArrayDeque<>(starts);
        ask(earlier.removeFirst());
    }

    /** The quote says there was a trade at this time. */
    public void traded(Instant time) {
        Instant from;
        synchronized (this) {
            if (closed || lastTrade != null && !time.isAfter(lastTrade)) return;
            lastTrade = time;
            from = latest == null ? null : better(latest);
            if (from != null) latest = null;
        }
        if (from != null) worker.execute(() -> ask(from));
    }

    private void ask(Instant from) {
        Subscription before;
        long mine;
        synchronized (this) {
            if (closed) return;
            mine = ++asked;
            start = from;
            before = running;
            running = null;
        }
        if (before != null) before.close();
        Subscription created = ticks.subscribe(listing, new TickHistoryRequest(from, limit), snapshot -> received(mine, snapshot), failure -> {
            if (current(mine)) onError.accept(failure);
        });
        synchronized (this) {
            if (!closed && asked == mine) {
                running = created;
                return;
            }
        }
        created.close();
    }

    private synchronized boolean current(long question) {
        return !closed && asked == question;
    }

    private void received(long question, TickHistorySnapshot snapshot) {
        Instant from;
        synchronized (this) {
            if (closed || asked != question) return;
            from = better(snapshot);
            latest = from == null ? snapshot : null;
            // Nothing more from this one: its successor is on the way.
            if (from != null) asked++;
        }
        if (from == null) onSnapshot.accept(snapshot);
        else worker.execute(() -> ask(from));
    }

    /** From when on to ask instead, or null when this answer will do. */
    private Instant better(TickHistorySnapshot snapshot) {
        if (snapshot.ticks().isEmpty()) return snapshot.incomplete() > 0 ? null : earlier.pollFirst();
        if (!snapshot.limitReached() || lastTrade == null) return null;
        Instant first = snapshot.ticks().getFirst().time(), newest = snapshot.ticks().getLast().time();
        if (newest.isBefore(first)) return null;
        if (!lastTrade.isAfter(newest.plus(LAG))) return null;
        // As many trades took this long. Half of it leaves room for busier times and for what is still to come.
        Instant from = lastTrade.minus(Duration.between(first, newest).dividedBy(2));
        if (from.isBefore(newest)) from = newest;
        return from.isAfter(start) ? from : null;
    }

    @Override public void close() {
        Subscription before;
        synchronized (this) {
            closed = true;
            before = running;
            running = null;
        }
        if (before != null) before.close();
    }
}
