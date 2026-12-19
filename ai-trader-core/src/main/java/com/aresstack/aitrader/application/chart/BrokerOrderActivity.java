package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;

import java.util.ArrayList;
import java.util.List;

/**
 * Translate the broker's own orders (as the orders panel shows them) into the chart's
 * {@link TradeActivity}, so orders panel and chart markers read the same data.
 *
 * <p>The order type is taken only from confirmed broker data. The broker's type text is not
 * verified against real orders yet, so no text is confirmed and every order's type stays
 * {@code null} ("unknown"); it is deliberately not derived from the limit and stop prices. The
 * chart then shows the reported limit and stop prices without claiming an order type. Currencies
 * are not part of the order data and stay {@code null}; the chart then compares instrument and
 * venue only.
 */
public final class BrokerOrderActivity {
    private BrokerOrderActivity() {
    }

    /** Current orders and executions of the given orders; positions stay empty. */
    public static TradeActivity of(List<BrokerOrder> orders) {
        return of(orders, TradeActivity.OrderState.CURRENT);
    }

    /** Orders and executions of the given orders in the given state; positions stay empty. */
    public static TradeActivity of(List<BrokerOrder> orders, TradeActivity.OrderState state) {
        if (state == TradeActivity.OrderState.UNAVAILABLE) return TradeActivity.UNAVAILABLE;
        if ((orders == null || orders.isEmpty()) && state == TradeActivity.OrderState.CURRENT) return TradeActivity.EMPTY;
        List<TradeActivity.Order> result = new ArrayList<>();
        List<TradeActivity.Execution> executions = new ArrayList<>();
        for (BrokerOrder order : orders == null ? List.<BrokerOrder>of() : orders) {
            if (order == null) continue;
            result.add(new TradeActivity.Order(order.id(), order.instrumentId(), order.exchangeId(), null,
                    order.side(), type(order), order.quantity(), order.limit(), order.stop(), order.status()));
            for (OrderExecution execution : order.executions()) {
                executions.add(new TradeActivity.Execution(order.id(), order.instrumentId(), order.exchangeId(), null,
                        order.side(), execution.quantity(), execution.price(), execution.time(),
                        execution.bookingStatus()));
            }
        }
        return new TradeActivity(result, executions, List.of(), state);
    }

    /**
     * The order type as far as the broker confirms it; {@code null} for unknown. Add a mapping
     * here only once a broker type text has been verified with real orders.
     */
    static OrderDraft.Type type(BrokerOrder order) {
        return null;
    }
}
