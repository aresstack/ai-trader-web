package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.domain.AccountId;

import java.util.function.Consumer;

/**
 * Read-only source of an account's own orders and executions. Positions come from
 * {@link AccountDataPort}; this port never changes or creates orders.
 *
 * <p>Every value belongs to the requested account only. When no order data can be obtained the
 * value is {@link TradeActivity#UNAVAILABLE}, never an empty list that would read as "no
 * orders"; outdated data is delivered as {@link TradeActivity.OrderState#STALE}.
 */
public interface TradeActivityPort {
    /** Orders and executions of the account; positions stay empty. */
    TradeActivity activity(AccountId account);

    /** Values for this account only: the current one at once, then every change. */
    default Subscription subscribe(AccountId account, Consumer<TradeActivity> onValue, Consumer<Throwable> onError) {
        throw new UnsupportedOperationException("Order updates are not available.");
    }

    /** For brokers whose order data contract is not confirmed yet: order data is unavailable. */
    static TradeActivityPort none() {
        return account -> TradeActivity.UNAVAILABLE;
    }
}
