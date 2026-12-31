package com.aresstack.aitrader.application.watchlist;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * Asks for something about many values without anybody waiting for it: one after the other with a short pause, the ones wanted
 * last first, because those are on screen. Nothing is asked without a connection; what was wanted then is asked as soon as
 * there is one. A value that failed is left alone for a while.
 *
 * @param <T> what is asked about, e.g. a listing
 */
public final class ReadingQueue<T> implements AutoCloseable {
    /** Reads what there is about one value and keeps the result; blocking. */
    @FunctionalInterface
    public interface Reader<T> {
        /** @return false when there is nothing to read about it, so it is not asked for again soon */
        boolean read(T value);
    }

    private static final Duration LEFT_ALONE = Duration.ofMinutes(20);

    private final Reader<T> reader;
    private final Function<T, String> key;
    private final Executor worker;
    private final Clock clock;
    private final long pause;
    private final Map<String, T> waiting = new LinkedHashMap<>();
    private final Map<String, Instant> failed = new HashMap<>();
    private final Runnable drained;
    private boolean online = true;
    private boolean working;
    /** What is being read at the moment; null for nothing. */
    private String current;
    private boolean closed;

    /**
     * @param key     tells the values apart
     * @param drained called on the worker whenever nothing is left to read
     */
    public ReadingQueue(Reader<T> reader, Function<T, String> key, Executor worker, Clock clock, Duration pause, Runnable drained) {
        this.reader = reader;
        this.key = key;
        this.worker = worker;
        this.clock = clock;
        this.pause = pause.toMillis();
        this.drained = drained;
    }

    /** Read these next, in this order. */
    public void want(Collection<T> values) {
        if (values.isEmpty()) return;
        synchronized (this) {
            if (closed) return;
            Instant now = clock.instant();
            Map<String, T> next = new LinkedHashMap<>();
            for (T value : values) {
                Instant refused = failed.get(key.apply(value));
                if (refused == null || Duration.between(refused, now).compareTo(LEFT_ALONE) >= 0) next.put(key.apply(value), value);
            }
            waiting.forEach(next::putIfAbsent);
            waiting.clear();
            waiting.putAll(next);
        }
        start();
    }

    /** Whether the value is on its way, so there is no point in asking again. */
    public synchronized boolean pending(T value) {
        return waiting.containsKey(key.apply(value)) || key.apply(value).equals(current);
    }

    /** Whether nothing came of asking about the value, so it is left alone for a while. */
    public synchronized boolean refused(T value) {
        Instant refused = failed.get(key.apply(value));
        return refused != null && Duration.between(refused, clock.instant()).compareTo(LEFT_ALONE) < 0;
    }

    /** With a new connection everything may be asked for again. */
    public void online(boolean connected) {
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
            T value;
            synchronized (this) {
                if (closed || !online || waiting.isEmpty()) {
                    working = false;
                    break;
                }
                String first = waiting.keySet().iterator().next();
                value = waiting.remove(first);
                current = first;
            }
            boolean done;
            try {
                done = reader.read(value);
            } catch (RuntimeException failure) {
                done = false;
            }
            synchronized (this) {
                current = null;
                // A connection that broke in the meantime is no fault of the value.
                if (!done && online) failed.put(key.apply(value), clock.instant());
                else failed.remove(key.apply(value));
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
