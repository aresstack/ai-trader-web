package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;

import java.util.Objects;
import java.util.Optional;

/**
 * Stands in front of a bank's order connection and turns every practice account away before the
 * connection is touched, reading included. The second lock besides {@link PracticeBroker}, which
 * knows no connection at all: even an order that were handed to the wrong desk ends here.
 */
public final class BankOrdersOnly implements OrderTradingPort {
    private final OrderTradingPort bank;

    public BankOrdersOnly(OrderTradingPort bank) {
        this.bank = Objects.requireNonNull(bank, "bank");
    }

    private static void refusePractice(AccountId account) {
        if (PracticeAccounts.isPractice(account)) throw new OrderRejectedException("Eine Übungsorder geht nie an die Bank.");
    }

    @Override public Optional<BrokerOrder> order(AccountId account, String orderId) {
        return PracticeAccounts.isPractice(account) ? Optional.empty() : bank.order(account, orderId);
    }

    @Override public Optional<BrokerOrder> findByRequest(AccountId account, String requestId) {
        return PracticeAccounts.isPractice(account) ? Optional.empty() : bank.findByRequest(account, requestId);
    }

    @Override public BrokerOrder place(AccountId account, String requestId, OrderDraft draft) {
        refusePractice(account);
        return bank.place(account, requestId, draft);
    }

    @Override public BrokerOrder change(AccountId account, String requestId, String orderId, OrderChange change) {
        refusePractice(account);
        return bank.change(account, requestId, orderId, change);
    }

    @Override public BrokerOrder cancel(AccountId account, String requestId, String orderId) {
        refusePractice(account);
        return bank.cancel(account, requestId, orderId);
    }

    @Override public BrokerOrder confirmHeld(AccountId account, String requestId, String orderId) {
        refusePractice(account);
        return bank.confirmHeld(account, requestId, orderId);
    }
}
