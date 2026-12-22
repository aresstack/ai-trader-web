package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.OrderDraft;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Lets a broker cost answer through only while it still belongs to what was asked: the same
 * account generation (no account switch, no reconnect in between), the same draft parameters,
 * and a request that was not closed. Everything else is dropped silently and counted; the
 * caller asks again for the new situation. Read only like the port it wraps.
 */
public final class GuardedOrderCosts implements OrderCostPort {
    private final OrderCostPort delegate;
    private final LongSupplier generation;
    private final AtomicLong discarded = new AtomicLong();

    /** @param generation the account generation, e.g. {@link AccountReading#generation()} */
    public GuardedOrderCosts(OrderCostPort delegate, LongSupplier generation) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.generation = Objects.requireNonNull(generation, "generation");
    }

    @Override public Optional<String> incompatibility(OrderDraft draft) {
        return delegate.incompatibility(draft);
    }

    @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
        long asked = generation.getAsLong();
        OrderCostKey key = OrderCostKey.of(draft);
        AtomicBoolean closed = new AtomicBoolean();
        Subscription inner = delegate.estimate(draft, estimate -> {
            if (closed.get() || generation.getAsLong() != asked || !key.equals(OrderCostKey.of(estimate.draft()))) {
                discarded.incrementAndGet();
                return;
            }
            onEstimate.accept(estimate);
        }, failure -> {
            if (closed.get() || generation.getAsLong() != asked) {
                discarded.incrementAndGet();
                return;
            }
            onError.accept(failure);
        });
        return () -> {
            closed.set(true);
            inner.close();
        };
    }

    /** Answers and failures that arrived too late and were dropped. */
    public long discarded() {
        return discarded.get();
    }
}
