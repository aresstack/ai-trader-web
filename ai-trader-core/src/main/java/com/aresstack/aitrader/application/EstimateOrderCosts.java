package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.OrderDraft;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Keep the cost preview of one order ticket consistent with its current draft.
 *
 * <p>A request only reads costs through {@link OrderCostPort}; it never places an order. Each
 * request gets a new generation: answers, errors and timeouts of older generations are dropped,
 * so a late answer can never be shown for a changed draft. Changing the draft turns a shown
 * preview into {@link Preview.Stale}; a new estimate must be requested explicitly.
 */
public final class EstimateOrderCosts implements AutoCloseable {
    /** What the ticket should show about costs. */
    public sealed interface Preview {
        /** No estimate requested for the current inputs. */
        record NotRequested() implements Preview { }
        /** Waiting for the provider. */
        record Pending(OrderDraft draft) implements Preview { }
        /** Provider answer for the current draft. */
        record Available(CostEstimate estimate) implements Preview { }
        /** No cost information can be requested for this draft; nothing was sent. */
        record Unavailable(OrderDraft draft, String reason) implements Preview { }
        /** The request was sent but failed or timed out. */
        record Failed(OrderDraft draft, String message) implements Preview { }
        /** The draft changed after the previous preview; it no longer applies. */
        record Stale(Preview previous) implements Preview { }
    }

    private final OrderCostPort port;
    private final Consumer<Preview> listener;
    private final Executor calls;
    private final ScheduledExecutorService timer;
    private final Duration timeout;
    private Preview current = new Preview.NotRequested();
    private long generation;
    private Subscription subscription;
    private ScheduledFuture<?> deadline;
    private boolean closed;

    /** Run provider calls on the timer as well; only for providers that never block. */
    public EstimateOrderCosts(OrderCostPort port, Consumer<Preview> listener,
                              ScheduledExecutorService timer, Duration timeout) {
        this(port, listener, timer, timer, timeout);
    }

    /**
     * @param listener receives every state change, possibly on the timer's or the provider's thread
     * @param calls runs provider calls and unsubscribes, which may block; owned by the caller
     * @param timer runs timeouts only, so a blocked provider call still fails on time; owned by the caller
     */
    public EstimateOrderCosts(OrderCostPort port, Consumer<Preview> listener, Executor calls,
                              ScheduledExecutorService timer, Duration timeout) {
        this.calls = Objects.requireNonNull(calls, "calls");
        this.port = Objects.requireNonNull(port, "port");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.timer = Objects.requireNonNull(timer, "timer");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
    }

    public synchronized Preview current() {
        return current;
    }

    /**
     * Request a fresh estimate for the draft, discarding any running request. Returns at once; the
     * provider is contacted on the calls executor, so slow transports never block the caller.
     */
    public void request(OrderDraft draft) {
        Objects.requireNonNull(draft, "draft");
        long requested;
        synchronized (this) {
            if (closed) return;
            requested = retire();
            var reason = port.incompatibility(draft);
            if (reason.isPresent()) {
                publish(requested, new Preview.Unavailable(draft, reason.get()));
                return;
            }
            publish(requested, new Preview.Pending(draft));
            deadline = timer.schedule(() -> fail(requested, draft, "Keine Antwort innerhalb von "
                    + timeout.toSeconds() + " s."), timeout.toMillis(), TimeUnit.MILLISECONDS);
        }
        try {
            calls.execute(() -> send(requested, draft));
        } catch (RejectedExecutionException stopped) {
            fail(requested, draft, "Kostenabruf beendet.");
        }
    }

    /** The draft changed: stop the running request and mark a shown preview as outdated. */
    public void draftChanged() {
        synchronized (this) {
            if (closed || current instanceof Preview.NotRequested || current instanceof Preview.Stale) return;
            Preview previous = current;
            publish(retire(), new Preview.Stale(previous));
        }
    }

    /** Forget every preview, e.g. after the ticket was cleared. */
    public void reset() {
        synchronized (this) {
            if (closed) return;
            publish(retire(), new Preview.NotRequested());
        }
    }

    private void send(long requested, OrderDraft draft) {
        synchronized (this) {
            if (closed || generation != requested) return;
        }
        Subscription created;
        try {
            created = port.estimate(draft, estimate -> answer(requested, estimate),
                    error -> fail(requested, draft, message(error)));
        } catch (RuntimeException failure) {
            fail(requested, draft, message(failure));
            return;
        }
        boolean keep;
        synchronized (this) {
            keep = !closed && generation == requested && !(current instanceof Preview.Failed);
            if (keep) subscription = created;
        }
        if (!keep && created != null) closeQuietly(created);
    }

    private void answer(long requested, CostEstimate estimate) {
        synchronized (this) {
            if (closed || generation != requested) return;
            if (current instanceof Preview.Failed) return;
            cancelDeadline();
            publish(requested, new Preview.Available(estimate));
        }
    }

    private void fail(long requested, OrderDraft draft, String message) {
        Subscription previous;
        synchronized (this) {
            if (closed || generation != requested || current instanceof Preview.Failed) return;
            cancelDeadline();
            previous = subscription;
            subscription = null;
            publish(requested, new Preview.Failed(draft, message));
        }
        if (previous != null) closeQuietly(previous);
    }

    /** Start a new generation and release the previous request; caller holds the lock. */
    private long retire() {
        cancelDeadline();
        Subscription previous = subscription;
        subscription = null;
        if (previous != null) {
            try {
                calls.execute(() -> closeQuietly(previous));
            } catch (RejectedExecutionException stopped) {
                closeQuietly(previous);
            }
        }
        return ++generation;
    }

    private void cancelDeadline() {
        if (deadline != null) deadline.cancel(false);
        deadline = null;
    }

    private void publish(long requested, Preview preview) {
        if (generation != requested) return;
        current = preview;
        listener.accept(preview);
    }

    private static String message(Throwable failure) {
        String text = failure == null ? null : failure.getMessage();
        return text == null || text.isBlank() ? "Kostenabruf fehlgeschlagen." : text;
    }

    private static void closeQuietly(Subscription value) {
        try {
            value.close();
        } catch (RuntimeException ignored) {
            // A failed unsubscribe must not hide the preview state.
        }
    }

    @Override public void close() {
        Subscription previous;
        synchronized (this) {
            if (closed) return;
            closed = true;
            generation++;
            cancelDeadline();
            previous = subscription;
            subscription = null;
        }
        if (previous != null) closeQuietly(previous);
    }
}
