package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.OrderDraft;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What a practice order costs, worked out in this application by the very rule that books it
 * later. The bank's cost service is never asked, because a practice order is none of its business.
 */
public final class PracticeOrderCosts implements OrderCostPort {
    private final PracticeBroker broker;
    private final Supplier<AccountId> account;

    public PracticeOrderCosts(PracticeBroker broker, Supplier<AccountId> account) {
        this.broker = broker;
        this.account = account;
    }

    @Override public Optional<String> incompatibility(OrderDraft draft) {
        return Optional.empty();
    }

    @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
        AccountId now = account.get();
        boolean[] closed = new boolean[1];
        broker.later(() -> {
            if (closed[0]) return;
            try {
                onEstimate.accept(broker.estimate(now, draft));
            } catch (RuntimeException failure) {
                onError.accept(failure);
            }
        });
        return () -> closed[0] = true;
    }
}
