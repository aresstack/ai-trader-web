package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;

import java.math.BigDecimal;
import java.util.Optional;

/** The price that values what a working order reserves, as far as the broker data states one. */
final class OrderPrices {
    private OrderPrices() {
    }

    /** The shared order state carries no price yet, so the value of a working buy order is unknown. */
    static Optional<BigDecimal> of(BrokerOrderState order) {
        return Optional.empty();
    }
}
