package com.aresstack.aitrader.application.trading;

import com.aresstack.aitrader.domain.BrokerOrder;

import java.util.Objects;
import java.util.Optional;

/**
 * Outcome of one confirmed preview.
 *
 * <p>{@link Outcome#PENDING} and {@link Outcome#UNKNOWN} are not failures: the broker may still
 * execute the request. They block a repetition until {@link ManageOrders#reconcile} found the
 * final state.
 */
public record OrderSubmission(OrderPreview preview, Outcome outcome, Optional<BrokerOrder> order,
                              Reason reason, String message) {

    public enum Outcome {
        /** The broker confirmed the request. */
        ACCEPTED,
        /** The broker received the request but has not finished it, e.g. a requested cancellation. */
        PENDING,
        /** The bank waits for an approval outside of the application. */
        APPROVAL_REQUIRED,
        /** Refused by the broker or by a local check; nothing was executed. */
        REJECTED,
        /** No answer in time and no trace at the broker yet; the request may still be executed. */
        UNKNOWN
    }

    /** Why a request was refused or is unclear; {@link #NONE} for a regular broker answer. */
    public enum Reason {
        NONE,
        READ_ONLY,
        PREVIEW_EXPIRED,
        ALREADY_SUBMITTED,
        ORDER_NOT_FOUND,
        ORDER_NOT_MODIFIABLE,
        ORDER_BUSY,
        ORDER_CHANGED_SINCE_PREVIEW,
        QUANTITY_BELOW_EXECUTED,
        PREVIOUS_OUTCOME_UNCLEAR,
        BROKER_REJECTED,
        /** The broker holds the order until its notices are confirmed. */
        BROKER_NOTICE,
        TIMEOUT
    }

    public OrderSubmission {
        Objects.requireNonNull(preview, "preview");
        Objects.requireNonNull(outcome, "outcome");
        order = order == null ? Optional.empty() : order;
        reason = reason == null ? Reason.NONE : reason;
        message = message == null ? "" : message;
    }

    public String requestId() {
        return preview.requestId();
    }

    /** True while the broker may still act on the request. */
    public boolean unresolved() {
        return outcome == Outcome.PENDING || outcome == Outcome.APPROVAL_REQUIRED || outcome == Outcome.UNKNOWN;
    }
}
