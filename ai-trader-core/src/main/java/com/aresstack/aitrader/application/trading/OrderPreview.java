package com.aresstack.aitrader.application.trading;

import com.aresstack.aitrader.application.ReviewOrderDraft;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Everything the user has to see before confirming one binding operation.
 *
 * <p>A preview is valid for one confirmation until {@code expiresAt}. Its {@code requestId} is
 * the idempotency key of the operation: confirming the same preview twice never sends twice.
 * For a change or cancellation the preview records the order's state and executed quantity it
 * was built on; when either changed in the meantime the confirmation is refused.
 */
public record OrderPreview(String requestId, OrderOperation operation, AccountId account,
                           Optional<OrderDraft> draft, Optional<ReviewOrderDraft.Review> review,
                           Optional<BrokerOrder> currentOrder, Optional<OrderChange> change,
                           BigDecimal executedQuantity, List<Notice> notices,
                           Instant createdAt, Instant expiresAt) {

    /** Additional facts for the confirmation dialog. */
    public enum Notice {
        /** An identical order was sent a moment ago; this may be an accidental double entry. */
        IDENTICAL_ORDER_RECENTLY_SENT,
        /** The order is partly executed; the change or cancellation only affects the open rest. */
        PARTIALLY_EXECUTED
    }

    public OrderPreview {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(account, "account");
        draft = draft == null ? Optional.empty() : draft;
        review = review == null ? Optional.empty() : review;
        currentOrder = currentOrder == null ? Optional.empty() : currentOrder;
        change = change == null ? Optional.empty() : change;
        executedQuantity = executedQuantity == null ? BigDecimal.ZERO : executedQuantity;
        notices = notices == null ? List.of() : List.copyOf(notices);
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }

    public Optional<String> orderId() {
        return currentOrder.map(BrokerOrder::id);
    }

    public boolean expired(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
