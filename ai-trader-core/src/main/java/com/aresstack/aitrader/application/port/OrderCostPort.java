package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.OrderDraft;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Read-only source of broker cost previews.
 *
 * <p>The port deliberately offers no way to place, change or cancel an order. Implementations
 * must use a separate, non-binding cost service and must only send parameters whose encoding has
 * been confirmed; drafts they cannot express are reported through {@link #incompatibility}.
 */
public interface OrderCostPort {
    /**
     * Why this draft cannot be priced with confirmed parameters; empty when a request is possible.
     * Must not contact the broker.
     */
    Optional<String> incompatibility(OrderDraft draft);

    /** Request the provider's estimate; the provider may deliver updated values until closed. */
    Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError);

    /** A port that never contacts anyone and reports the given reason for every draft. */
    static OrderCostPort unavailable(String reason) {
        Objects.requireNonNull(reason, "reason");
        return new OrderCostPort() {
            @Override public Optional<String> incompatibility(OrderDraft draft) {
                return Optional.of(reason);
            }

            @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate,
                                                   Consumer<Throwable> onError) {
                throw new IllegalStateException(reason);
            }
        };
    }
}
