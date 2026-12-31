package com.aresstack.aitrader.application.today;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

/**
 * A value that is fetched in the background and kept for a while: whoever reads it never waits. Reading a value that
 * has grown old starts the next fetch and answers with the old one meanwhile.
 */
public final class Kept<T> {
    private final Executor worker;
    private final LongSupplier nanos;
    private final long every;
    private final long retry;
    private final Callable<T> fetch;
    private T value;
    private boolean running;
    private boolean answered;
    private boolean due = true;
    private long askAt;
    private long askedAt;

    /**
     * @param worker runs the fetch
     * @param nanos  a clock that never stands still, such as {@code System::nanoTime}
     * @param every  how long a value stands before it is fetched again
     * @param retry  the pause after a fetch that failed
     * @param fetch  may block and throw; null counts as "there is none"
     */
    public Kept(Executor worker, LongSupplier nanos, Duration every, Duration retry, Callable<T> fetch) {
        this.worker = Objects.requireNonNull(worker, "worker");
        this.nanos = Objects.requireNonNull(nanos, "nanos");
        this.every = every.toNanos();
        this.retry = retry.toNanos();
        this.fetch = Objects.requireNonNull(fetch, "fetch");
    }

    /** What is known now; asks for more when it is time. */
    public Optional<T> get() {
        boolean ask;
        synchronized (this) {
            ask = !running && (due || nanos.getAsLong() - askAt >= 0);
            if (ask) running = true;
        }
        if (ask) {
            try {
                worker.execute(this::run);
            } catch (RuntimeException rejected) {
                done(null, false);
            }
        }
        synchronized (this) {
            return Optional.ofNullable(value);
        }
    }

    /** No answer has come yet, not even that there is none. */
    public synchronized boolean pending() {
        return !answered;
    }

    /** Whether there is a value; asks for nothing. */
    public synchronized boolean known() {
        return value != null;
    }

    /** The next reading asks again. */
    public synchronized void expire() {
        due = true;
    }

    /** The next reading asks again if the last answer came longer ago than this: something newer is known to exist. */
    public synchronized void notOlderThan(Duration age) {
        if (answered && nanos.getAsLong() - askedAt > age.toNanos()) due = true;
    }

    private void run() {
        T fetched = null;
        boolean good = false;
        try {
            fetched = fetch.call();
            good = true;
        } catch (Exception failure) {
            // The value known so far stays; the next reading after the pause asks again.
        } finally {
            done(fetched, good);
        }
    }

    private synchronized void done(T fetched, boolean good) {
        if (good) value = fetched;
        running = false;
        answered = true;
        due = false;
        askedAt = nanos.getAsLong();
        askAt = askedAt + (good ? every : retry);
    }
}
