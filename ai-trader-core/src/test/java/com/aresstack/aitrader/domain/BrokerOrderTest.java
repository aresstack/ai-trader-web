package com.aresstack.aitrader.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BrokerOrderTest {
    private static OrderExecution execution(String quantity, String price) {
        return new OrderExecution(new BigDecimal(quantity), new BigDecimal(price), null, ExecutionBookingStatus.UNKNOWN);
    }

    private static BrokerOrder order(String quantity, String reported, OrderLifecycleStatus status,
                                     List<OrderExecution> executions) {
        return new BrokerOrder("1", "SYN", null, null, null, quantity == null ? null : new BigDecimal(quantity),
                null, null, null, status, OrderActionState.NONE, reported == null ? null : new BigDecimal(reported),
                executions, null, null);
    }

    @Test void partialExecutionHasWeightedAveragePrice() {
        BrokerOrder order = order("10", null, OrderLifecycleStatus.ACTIVE,
                List.of(execution("4", "10"), execution("2", "13")));
        assertEquals(0, new BigDecimal("6").compareTo(order.executedQuantity()));
        assertEquals(0, new BigDecimal("11").compareTo(order.averageExecutionPrice()));
        assertEquals(BrokerOrder.FillState.PARTIAL, order.fillState());
    }

    @Test void reportedExecutedQuantityWinsOverTheSum() {
        BrokerOrder order = order("10", "10", OrderLifecycleStatus.FILLED, List.of(execution("4", "10")));
        assertEquals(0, BigDecimal.TEN.compareTo(order.executedQuantity()));
        assertEquals(BrokerOrder.FillState.FULL, order.fillState());
    }

    @Test void missingValuesStayMissing() {
        BrokerOrder order = new BrokerOrder("7", OrderLifecycleStatus.ACTIVE, OrderActionState.NONE, List.of());
        assertNull(order.executedQuantity());
        assertNull(order.averageExecutionPrice());
        assertNull(order.instrumentId());
        assertNull(order.lastChange());
        assertEquals(BrokerOrder.FillState.NONE, order.fillState());
        assertEquals(BrokerOrder.FillState.UNKNOWN,
                order(null, "3", OrderLifecycleStatus.ACTIVE, List.of()).fillState());
    }

    @Test void lastChangeConsidersExecutions() {
        Instant created = Instant.parse("2026-12-18T09:00:00Z");
        Instant executed = created.plusSeconds(90);
        BrokerOrder order = new BrokerOrder("1", null, null, null, null, null, null, null, null,
                OrderLifecycleStatus.FILLED, OrderActionState.NONE, null,
                List.of(new OrderExecution(BigDecimal.ONE, BigDecimal.ONE, executed, ExecutionBookingStatus.BOOKED)),
                created, null);
        assertEquals(executed, order.lastChange());
    }
}
