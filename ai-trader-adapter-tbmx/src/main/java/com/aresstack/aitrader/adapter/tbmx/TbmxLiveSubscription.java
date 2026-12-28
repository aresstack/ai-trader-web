package com.aresstack.aitrader.adapter.tbmx;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public final class TbmxLiveSubscription implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.adapter.tbmx.stream");
    private static final java.util.regex.Pattern TYPE = java.util.regex.Pattern.compile("\"type\":\"([A-Za-z]+)\"");
    private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("\"id\":\"([^\"]{1,40})\"");
    /** Broken deltas are logged a few times in full shape, then only every hundredth, so the log stays readable. */
    private static final java.util.concurrent.atomic.AtomicInteger BROKEN = new java.util.concurrent.atomic.AtomicInteger();
    private final String label;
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
        this("stream", onValue, onError, unsubscribe);
    }

    TbmxLiveSubscription(String label, Consumer<String> onValue, Consumer<Throwable> onError, Runnable unsubscribe) {
        this.label = label;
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
                    String next;
                    try {
                        next = delta.apply(previous, frame.payload());
                    } catch (RuntimeException failure) {
                        // The shape of the delta, never its text: enough to correct the decoder.
                        int count = BROKEN.incrementAndGet();
                        if (count <= 10 || count % 100 == 0) {
                            LOG.log(System.Logger.Level.WARNING, "{0}: delta not applied ({1}); basis {2} chars, delta {3}",
                                    label, failure.getMessage(), previous.length(), TbmxTextDelta.shape(frame.payload()));
                        }
                        throw failure;
                    }
                    publish(next);
                    break;
                case "C":
                    LOG.log(System.Logger.Level.INFO, "{0}: completed by the server", label);
                    finish(null);
                    break;
                case "E":
                    finish(new Rejected());
                    break;
                default:
                    break;
            }
        } catch (RuntimeException failure) {
            finish(failure);
        }
    }

    /** The server refused the request itself; asking again would be refused again. */
    static final class Rejected extends IllegalStateException {
        Rejected() {
            super("TBMX-Abonnement vom Server abgelehnt.");
        }
    }

    /** Service and listing of a topic for the log, e.g. {@code ticker DE0008469008.IX}; nothing else of the request. */
    static String label(String topic) {
        if (topic == null) return "stream";
        java.util.regex.Matcher type = TYPE.matcher(topic);
        java.util.regex.Matcher id = ID.matcher(topic);
        return (type.find() ? type.group(1) : "stream") + (id.find() ? " " + id.group(1) : "");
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
