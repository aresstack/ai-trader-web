package com.aresstack.aitrader.adapter.comdirect.informer;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Keeps a browser open between questions. Starting one takes seconds, and questions to the finders come in a
 * row, so it closes only when nobody has asked anything for a while. One question at a time uses it; whoever
 * comes meanwhile gets a browser of their own for that question.
 */
final class KeptBrowser implements AutoCloseable {
    /** A browser that is gone fails at once. A provider that does not answer takes its time and is not asked twice. */
    private static final Duration GONE = Duration.ofSeconds(3);
    private static final Duration END = Duration.ofSeconds(2);

    private final Supplier<BrowserBridge> browsers;
    private final Duration idle;
    private final ReentrantLock use = new ReentrantLock();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kept-browser");
        thread.setDaemon(true);
        return thread;
    });
    /** Read and changed only by whoever holds {@link #use}. */
    private BrowserBridge kept;
    private long lastUse;
    private volatile boolean closed;

    /** @param idle how long the browser stays open after the last question */
    KeptBrowser(Supplier<BrowserBridge> browsers, Duration idle) {
        this.browsers = browsers;
        this.idle = idle;
    }

    <T> T ask(Function<BrowserBridge, T> question) {
        if (closed || !use.tryLock()) {
            try (BrowserBridge own = browsers.get()) {
                return question.apply(own);
            }
        }
        try {
            if (kept != null) {
                long start = System.nanoTime();
                try {
                    return question.apply(kept);
                } catch (RuntimeException failure) {
                    drop();
                    if (System.nanoTime() - start > GONE.toNanos()) throw failure;
                }
            }
            kept = browsers.get();
            try {
                return question.apply(kept);
            } catch (RuntimeException failure) {
                drop();
                throw failure;
            }
        } finally {
            lastUse = System.nanoTime();
            if (kept != null) closeLater();
            use.unlock();
        }
    }

    private void closeLater() {
        try {
            timer.schedule(this::closeIdle, idle.toMillis() + 1, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ending) {
            drop();
        }
    }

    /** Closes the browser unless somebody used it again; every use looks after itself. */
    private void closeIdle() {
        if (!use.tryLock()) return;
        try {
            if (System.nanoTime() - lastUse >= idle.toNanos()) drop();
        } finally {
            use.unlock();
        }
    }

    private void drop() {
        BrowserBridge gone = kept;
        kept = null;
        if (gone == null) return;
        try {
            gone.close();
        } catch (RuntimeException ignored) {
            // It is of no use any more, whether it closes properly or not.
        }
    }

    /** Ends the kept browser. A question still on its way is waited for only shortly; the browser ends with the program at the latest. */
    @Override public void close() {
        closed = true;
        timer.shutdownNow();
        try {
            if (!use.tryLock(END.toMillis(), TimeUnit.MILLISECONDS)) return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        try {
            drop();
        } finally {
            use.unlock();
        }
    }
}
