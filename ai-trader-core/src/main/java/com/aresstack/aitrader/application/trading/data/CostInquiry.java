package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.OrderDraft;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The broker cost information of one order preview. It holds at most one answer, and only for
 * the parameters currently shown: as soon as a parameter, the listing or the account changes,
 * call {@link #invalidate()} or {@link #request(OrderDraft)} and the old answer is gone at once,
 * not when the new one arrives. An answer to an earlier request never becomes the current one.
 * Never contacts the broker for anything but the non-binding cost information.
 */
public final class CostInquiry implements AutoCloseable {
    public enum Status {
        /** Nothing asked for the current parameters. */
        NONE,
        /** Asked, no answer yet. */
        PENDING,
        /** The broker answered for exactly the current parameters. */
        CONFIRMED,
        /** The request failed. */
        FAILED,
        /** The broker cost information cannot be asked for this draft; the note says why. */
        UNAVAILABLE
    }

    /** @param estimate present exactly when the status is {@link Status#CONFIRMED} */
    public record View(Status status, Optional<CostEstimate> estimate, String note) {
        static final View NONE = new View(Status.NONE, Optional.empty(), "");
    }

    private final OrderCostPort port;
    private final Consumer<View> onChange;
    private Subscription running;
    private long request;
    private View view = View.NONE;

    public CostInquiry(OrderCostPort port, Consumer<View> onChange) {
        this.port = Objects.requireNonNull(port, "port");
        this.onChange = onChange == null ? ignored -> { } : onChange;
    }

    public synchronized View view() {
        return view;
    }

    /** Forget the answer and stop a running request; call on every parameter or selection change. */
    public void invalidate() {
        set(stop(), View.NONE);
    }

    /** Ask for this draft; whatever was known for another draft is dropped first. */
    public void request(OrderDraft draft) {
        Objects.requireNonNull(draft, "draft");
        long id = stop();
        Optional<String> obstacle = port.incompatibility(draft);
        if (obstacle.isPresent()) {
            set(id, new View(Status.UNAVAILABLE, Optional.empty(), obstacle.get()));
            return;
        }
        set(id, new View(Status.PENDING, Optional.empty(), ""));
        Subscription created;
        try {
            created = port.estimate(draft,
                    estimate -> set(id, new View(Status.CONFIRMED, Optional.of(estimate), "")),
                    failure -> set(id, new View(Status.FAILED, Optional.empty(), message(failure))));
        } catch (RuntimeException failure) {
            set(id, new View(Status.FAILED, Optional.empty(), message(failure)));
            return;
        }
        synchronized (this) {
            if (request == id) {
                running = created;
                return;
            }
        }
        created.close();
    }

    /** Stop the running request and start a new request number; returns that number. */
    private long stop() {
        Subscription previous;
        long id;
        synchronized (this) {
            previous = running;
            running = null;
            id = ++request;
        }
        if (previous != null) previous.close();
        return id;
    }

    private void set(long id, View next) {
        synchronized (this) {
            if (request != id) return;
            view = next;
        }
        onChange.accept(next);
    }

    private static String message(Throwable failure) {
        return failure.getMessage() == null ? "Kostenauskunft fehlgeschlagen." : failure.getMessage();
    }

    @Override public void close() {
        invalidate();
    }
}
