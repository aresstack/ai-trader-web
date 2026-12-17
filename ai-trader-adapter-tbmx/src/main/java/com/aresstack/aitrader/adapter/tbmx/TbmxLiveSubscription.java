package com.aresstack.aitrader.adapter.tbmx;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public final class TbmxLiveSubscription implements AutoCloseable {
    private final Consumer<String> onValue;
    private final Consumer<Throwable> onError;
    private final Runnable unsubscribe;
    private final ExecutorService callbacks = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "tbmx-subscription-callback");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final TbmxTextDelta delta = new TbmxTextDelta();
    private String previous;

    TbmxLiveSubscription(Consumer<String> onValue, Consumer<Throwable> onError, Runnable unsubscribe) {
        this.onValue = onValue;
        this.onError = onError;
        this.unsubscribe = unsubscribe;
    }

    void accept(TbmxFrames frame) {
        if (closed.get()) return;
        try {
            switch (frame.type()) {
                case "A":
                    publish(frame.payload());
                    break;
                case "D":
                    if (previous == null) throw new IllegalStateException("Snapshot fehlt vor Delta.");
                    publish(delta.apply(previous, frame.payload()));
                    break;
                case "C":
                    finish(null);
                    break;
                case "E":
                    finish(new IllegalStateException("TBMX-Abonnement vom Server abgelehnt."));
                    break;
                default:
                    break;
            }
        } catch (RuntimeException failure) {
            finish(failure);
        }
    }

    private void publish(String value) {
        previous = value;
        callbacks.execute(() -> {
            if (cancelled.get()) return;
            try {
                onValue.accept(value);
            } catch (RuntimeException failure) {
                finish(failure);
            }
        });
    }

    void finish(Throwable failure) {
        if (!closed.compareAndSet(false, true)) return;
        unsubscribe.run();
        if (failure != null) callbacks.execute(() -> onError.accept(failure));
        callbacks.shutdown();
    }

    boolean isClosed() {
        return closed.get();
    }

    @Override public void close() {
        cancelled.set(true);
        finish(null);
    }
}
