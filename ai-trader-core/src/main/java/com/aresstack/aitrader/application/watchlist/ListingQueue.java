package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.domain.Listing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Reads something for many listings without anybody waiting for it: one listing after the other with a short pause, the ones
 * asked for last first, because those are on screen. Nothing is read without a connection; what was asked for then is read as
 * soon as there is one. A listing that failed is left alone for a while.
 */
final class ListingQueue implements AutoCloseable {
    /** Reads one listing and keeps the result; blocking. */
    @FunctionalInterface
    interface Reader {
        /** @return false when there is nothing to read for this listing, so it is not asked for again soon */
        boolean read(Listing listing);
    }

    private static final Duration LEFT_ALONE = Duration.ofMinutes(20);

    private final Reader reader;
    private final Executor worker;
    private final Clock clock;
    private final long pause;
    private final Map<String, Listing> waiting = new LinkedHashMap<>();
    private final Map<String, Instant> failed = new HashMap<>();
    private final Runnable drained;
    private boolean online = true;
    private boolean working;
    private boolean closed;

    /** @param drained called on the worker whenever nothing is left to read */
    ListingQueue(Reader reader, Executor worker, Clock clock, Duration pause, Runnable drained) {
        this.reader = reader;
        this.worker = worker;
        this.clock = clock;
        this.pause = pause.toMillis();
        this.drained = drained;
    }

    /** Read these next, in this order. */
    void want(Collection<Listing> listings) {
        if (listings.isEmpty()) return;
        synchronized (this) {
            if (closed) return;
            Instant now = clock.instant();
            Map<String, Listing> next = new LinkedHashMap<>();
            for (Listing listing : listings) {
                Instant refused = failed.get(listing.id().value());
                if (refused == null || Duration.between(refused, now).compareTo(LEFT_ALONE) >= 0) next.put(listing.id().value(), listing);
            }
            waiting.forEach(next::putIfAbsent);
            waiting.clear();
            waiting.putAll(next);
        }
        start();
    }

    /** Whether the listing is on its way or cannot be read at the moment, so there is no point in asking again. */
    synchronized boolean pending(Listing listing) {
        return waiting.containsKey(listing.id().value());
    }

    /** With a new connection everything may be asked for again. */
    void online(boolean connected) {
        synchronized (this) {
            if (connected && !online) failed.clear();
            online = connected;
        }
        start();
    }

    private void start() {
        synchronized (this) {
            if (working || closed || !online || waiting.isEmpty()) return;
            working = true;
        }
        try {
            worker.execute(this::work);
        } catch (RuntimeException refused) {
            // The program is closing.
            synchronized (this) {
                working = false;
            }
        }
    }

    private void work() {
        while (true) {
            Listing listing;
            synchronized (this) {
                if (closed || !online || waiting.isEmpty()) {
                    working = false;
                    break;
                }
                String first = waiting.keySet().iterator().next();
                listing = waiting.remove(first);
            }
            boolean done;
            try {
                done = reader.read(listing);
            } catch (RuntimeException failure) {
                done = false;
            }
            synchronized (this) {
                // A connection that broke in the meantime is no fault of the listing.
                if (!done && online) failed.put(listing.id().value(), clock.instant());
                else failed.remove(listing.id().value());
            }
            if (!rest()) {
                synchronized (this) {
                    working = false;
                }
                return;
            }
        }
        drained.run();
    }

    private boolean rest() {
        if (pause <= 0) return true;
        try {
            Thread.sleep(pause);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override public synchronized void close() {
        closed = true;
        waiting.clear();
    }
}
