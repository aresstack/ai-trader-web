package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;

import java.util.Optional;

/**
 * Binding order operations of a broker.
 *
 * <p>Only {@link com.aresstack.aitrader.application.trading.ManageOrders} may call the binding
 * methods: it adds the preview, the explicit confirmation, the read-only lock and the protection
 * against duplicates. Every binding call carries a client request id that the adapter must pass
 * on to the broker where the protocol allows it, so that a request with an unclear outcome can be
 * found again instead of being sent a second time.
 *
 * <p>Implementations report a timeout with {@link OrderTimeoutException} and must not retry a
 * binding call on their own.
 */
public interface OrderTradingPort {
    /** Current state of one order, or empty when the broker does not know it. Read-only. */
    Optional<BrokerOrder> order(AccountId account, String orderId);

    /** Order created or touched by an earlier request with this id, if the broker knows it. Read-only. */
    Optional<BrokerOrder> findByRequest(AccountId account, String requestId);

    BrokerOrder place(AccountId account, String requestId, OrderDraft draft);

    BrokerOrder change(AccountId account, String requestId, String orderId, OrderChange change);

    BrokerOrder cancel(AccountId account, String requestId, String orderId);

    /** The broker refused the request; nothing was executed. */
    final class OrderRejectedException extends RuntimeException {
        public OrderRejectedException(String reason) { super(reason); }
    }

    /** No answer in time: the request may or may not have reached the broker. */
    final class OrderTimeoutException extends RuntimeException {
        public OrderTimeoutException(String message) { super(message); }
    }

    /**
     * The bank needs an approval outside of this application, for example in its TAN app.
     * The request is held by the bank; its outcome has to be looked up afterwards.
     */
    final class BankApprovalRequiredException extends RuntimeException {
        public BankApprovalRequiredException(String instruction) { super(instruction); }
    }
}
