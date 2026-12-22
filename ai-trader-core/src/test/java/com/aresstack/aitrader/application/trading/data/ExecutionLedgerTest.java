package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Every execution counts once, whatever the broker replays; real further fills still count. */
class ExecutionLedgerTest {
    private static final Instant T1 = Instant.parse("2026-03-02T09:30:00Z");
    private static final Instant T2 = T1.plusSeconds(60);

    private final ExecutionLedger ledger = new ExecutionLedger();

    @Test
    void untouchedOrdersPassThroughUnchanged() {
        BrokerOrder order = order(null, fill("200", T1), fill("100", T2));
        ExecutionLedger.Reading reading = ledger.accept(List.of(order), true);
        assertSame(order, reading.orders().get(0));
        assertEquals(0, reading.dropped());
    }

    @Test
    void replayAfterResyncIsDropped() {
        ledger.accept(List.of(order(null, fill("200", T1))), true);
        ExecutionLedger.Reading reading = ledger.accept(List.of(order(null, fill("200", T1), fill("200", T1))), true);

        assertEquals(0, new BigDecimal("200").compareTo(reading.orders().get(0).executedQuantity()));
        assertEquals(1, reading.dropped());
        assertEquals(1, ledger.dropped());
    }

    @Test
    void doubledNewFillInTheFirstSnapshotCountsOnce() {
        ExecutionLedger.Reading reading = ledger.accept(List.of(order(null, fill("200", T1), fill("100", T2), fill("100", T2))), true);
        assertEquals(0, new BigDecimal("300").compareTo(reading.orders().get(0).executedQuantity()));
        assertEquals(2, reading.orders().get(0).executions().size());
    }

    @Test
    void identicalFillsArrivingOneAfterAnotherInARunningStreamStaySeparate() {
        ledger.accept(List.of(order(null, fill("100", T1))), true);
        ExecutionLedger.Reading reading = ledger.accept(List.of(order(null, fill("100", T1), fill("100", T1))), false);

        assertEquals(0, new BigDecimal("200").compareTo(reading.orders().get(0).executedQuantity()),
                "equal values alone do not make two executions one");
        assertEquals(0, reading.dropped());
    }

    @Test
    void brokersCumulativeFigureSettlesIt() {
        ledger.accept(List.of(order(null, fill("100", T1))), true);
        ExecutionLedger.Reading reading = ledger.accept(List.of(order("100", fill("100", T1), fill("100", T1))), false);

        assertEquals(1, reading.orders().get(0).executions().size());
        assertEquals(0, new BigDecimal("100").compareTo(reading.orders().get(0).executedQuantity()));
    }

    @Test
    void fillsBeyondTheOrderQuantityAreReplays() {
        BrokerOrder order = new BrokerOrder("O1", "TEST-A", "TESTX", OrderDraft.Side.SELL, "Limit", new BigDecimal("300"), null, null, null,
                OrderLifecycleStatus.FILLED, OrderActionState.NONE, null, List.of(fill("300", null), fill("300", null)), null, null);
        ExecutionLedger.Reading reading = ledger.accept(List.of(order), true);
        assertEquals(0, new BigDecimal("300").compareTo(reading.orders().get(0).executedQuantity()));
    }

    @Test
    void droppedReplayStaysDroppedAndIsCountedOnce() {
        ledger.accept(List.of(order(null, fill("200", T1))), true);
        ledger.accept(List.of(order(null, fill("200", T1), fill("200", T1))), true);
        ExecutionLedger.Reading next = ledger.accept(List.of(order(null, fill("200", T1), fill("200", T1), fill("50", T2))), false);

        assertEquals(0, new BigDecimal("250").compareTo(next.orders().get(0).executedQuantity()));
        assertEquals(1, ledger.dropped());
    }

    @Test
    void sameValuesInDifferentOrdersAreDifferentFills() {
        List<BrokerOrder> orders = new ArrayList<>();
        orders.add(order(null, fill("100", T1)));
        orders.add(new BrokerOrder("O2", "TEST-A", "TESTX", OrderDraft.Side.SELL, "Limit", new BigDecimal("500"), null, null, null,
                OrderLifecycleStatus.ACTIVE, OrderActionState.NONE, null, List.of(fill("100", T1)), null, null));
        ExecutionLedger.Reading reading = ledger.accept(orders, true);
        assertEquals(0, reading.dropped());
        assertEquals(1, reading.orders().get(1).executions().size());
    }

    private static BrokerOrder order(String reportedExecuted, OrderExecution... executions) {
        return new BrokerOrder("O1", "TEST-A", "TESTX", OrderDraft.Side.SELL, "Limit", new BigDecimal("500"), new BigDecimal("2.12"), null,
                null, OrderLifecycleStatus.ACTIVE, OrderActionState.NONE, reportedExecuted == null ? null : new BigDecimal(reportedExecuted),
                List.of(executions), null, null);
    }

    private static OrderExecution fill(String quantity, Instant time) {
        return new OrderExecution(new BigDecimal(quantity), new BigDecimal("2.12"), time, ExecutionBookingStatus.BOOKED);
    }
}
