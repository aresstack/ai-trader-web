package com.aresstack.aitrader.application;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Runs tasks after a while, until it is closed with the program. A task that waits for minutes is otherwise kept until
 * its time comes, and with it everything it works with: a whole program that was closed long ago.
 */
public final class Later implements AutoCloseable {
    private final Set<CompletableFuture<Void>> waiting = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    /** @param worker runs the task when its time has come; may refuse once the program closes */
    public void after(Duration delay, Executor worker, Runnable task) {
        if (closed) return;
        CompletableFuture<Void> time = new CompletableFuture<>();
        // Its time may come in the very moment in which the program closes.
        time.thenRunAsync(() -> {
            if (!closed) task.run();
        }, worker);
        waiting.add(time);
        time.whenComplete((nothing, calledOff) -> waiting.remove(time));
        time.completeOnTimeout(null, delay.toMillis(), TimeUnit.MILLISECONDS);
        if (closed) time.cancel(false);
    }

    @Override public void close() {
        closed = true;
        waiting.forEach(time -> time.cancel(false));
    }
}
