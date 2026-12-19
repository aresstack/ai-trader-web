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
 * <p>The broker's order type text is not verified yet, so the chart type is derived only from
 * the prices the order carries: limit and stop give a stop-limit, one of them a limit or stop
 * order. An order without either price draws no line and gets no type. Currencies are not part
 * of the order data and stay {@code null}; the chart then compares instrument and venue only.
 */
public final class BrokerOrderActivity {
    private BrokerOrderActivity() {
    }

    /** Orders and executions of the given orders; positions stay empty. */
    public static TradeActivity of(List<BrokerOrder> orders) {
        if (orders == null || orders.isEmpty()) return TradeActivity.EMPTY;
        List<TradeActivity.Order> result = new ArrayList<>();
        List<TradeActivity.Execution> executions = new ArrayList<>();
        for (BrokerOrder order : orders) {
            if (order == null) continue;
            result.add(new TradeActivity.Order(order.id(), order.instrumentId(), order.exchangeId(), null,
                    order.side(), type(order), order.quantity(), order.limit(), order.stop(), order.status()));
            for (OrderExecution execution : order.executions()) {
                executions.add(new TradeActivity.Execution(order.id(), order.instrumentId(), order.exchangeId(), null,
                        order.side(), execution.quantity(), execution.price(), execution.time(),
                        execution.bookingStatus()));
            }
        }
        return new TradeActivity(result, executions, List.of());
    }

    static OrderDraft.Type type(BrokerOrder order) {
        boolean limit = order.limit() != null;
        boolean stop = order.stop() != null;
        if (limit && stop) return OrderDraft.Type.STOP_LIMIT;
        if (limit) return OrderDraft.Type.LIMIT;
        if (stop) return OrderDraft.Type.STOP;
        return null;
    }
}
