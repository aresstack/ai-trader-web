package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.domain.AccountId;

import java.util.function.Consumer;

/**
 * Read-only source of an account's own orders and executions. Positions come from
 * {@link AccountDataPort}; this port never changes or creates orders.
 */
public interface TradeActivityPort {
    /** Orders and executions of the account; positions stay empty. */
    TradeActivity activity(AccountId account);

    default Subscription subscribe(AccountId account, Consumer<TradeActivity> onValue, Consumer<Throwable> onError) {
        throw new UnsupportedOperationException("Order updates are not available.");
    }

    /** For brokers whose order data contract is not confirmed yet: no orders, no executions. */
    static TradeActivityPort none() {
        return account -> TradeActivity.EMPTY;
    }
}
