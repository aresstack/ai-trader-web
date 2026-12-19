package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic orders only: no account, instrument or amount of a real person. */
class OwnOrderBookTest {
    private static final Instant T0 = Instant.parse("2026-12-18T09:00:00Z");

    static BrokerOrder order(String id, String instrument, OrderLifecycleStatus status, String quantity,
                             List<OrderExecution> executions, Instant modified) {
        return new BrokerOrder(id, instrument, "SYN", OrderDraft.Side.BUY, "limit", new BigDecimal(quantity),
                new BigDecimal("10"), null, "GTC", status, OrderActionState.NONE, null, executions, T0, modified);
    }

    static OrderExecution execution(String quantity, String price, int minutes) {
        return new OrderExecution(new BigDecimal(quantity), new BigDecimal(price), T0.plusSeconds(60L * minutes),
                ExecutionBookingStatus.BOOKED);
    }

    @Test void emptySnapshotLoadsWithoutChanges() {
        OwnOrderBook book = new OwnOrderBook();
        assertFalse(book.loaded());
        assertTrue(book.replace(List.of()).isEmpty());
        assertTrue(book.loaded());
        assertTrue(book.orders().isEmpty());
        assertTrue(book.select(OrderFilter.OPEN, null).isEmpty());
    }

    @Test void firstSnapshotReportsNoChangesAndSortsNewestFirst() {
        OwnOrderBook book = new OwnOrderBook();
        List<OwnOrderBook.Change> changes = book.replace(List.of(
                order("1", "SYN.A", OrderLifecycleStatus.ACTIVE, "10", List.of(), T0.plusSeconds(10)),
                order("2", "SYN.B", OrderLifecycleStatus.FILLED, "5", List.of(execution("5", "9.5", 30)), null)));
        assertTrue(changes.isEmpty());
        assertEquals(List.of("2", "1"), book.orders().stream().map(BrokerOrder::id).toList());
    }

    @Test void reportsStateChangesFurtherExecutionsAndNewOrders() {
        OwnOrderBook book = new OwnOrderBook();
        book.replace(List.of(
                order("1", "SYN.A", OrderLifecycleStatus.ACTIVE, "10", List.of(), null),
                order("2", "SYN.A", OrderLifecycleStatus.ACTIVE, "10", List.of(execution("4", "10", 1)), null)));
        List<OwnOrderBook.Change> changes = book.replace(List.of(
                order("1", "SYN.A", OrderLifecycleStatus.CANCELED, "10", List.of(), null),
                order("2", "SYN.A", OrderLifecycleStatus.ACTIVE, "10",
                        List.of(execution("4", "10", 1), execution("3", "10.5", 2)), null),
                order("3", "SYN.B", OrderLifecycleStatus.ACCEPTED, "1", List.of(), null)));
        assertEquals(3, changes.size());
        OwnOrderBook.Change canceled = changes.stream().filter(c -> c.orderId().equals("1")).findFirst().orElseThrow();
        assertTrue(canceled.statusChanged());
        assertEquals(OrderLifecycleStatus.ACTIVE, canceled.previousStatus());
        assertEquals(OrderLifecycleStatus.CANCELED, canceled.status());
        OwnOrderBook.Change filled = changes.stream().filter(c -> c.orderId().equals("2")).findFirst().orElseThrow();
        assertTrue(filled.executionChanged());
        assertFalse(filled.statusChanged());
        assertEquals(0, new BigDecimal("7").compareTo(filled.executed()));
        assertTrue(changes.stream().filter(c -> c.orderId().equals("3")).findFirst().orElseThrow().added());
    }

    @Test void snapshotReplacesEverythingSoAReconnectLeavesNoStaleOrders() {
        OwnOrderBook book = new OwnOrderBook();
        book.replace(List.of(order("1", "SYN.A", OrderLifecycleStatus.ACTIVE, "10", List.of(), null)));
        book.clear();
        assertFalse(book.loaded());
        List<OwnOrderBook.Change> changes = book.replace(List.of(
                order("2", "SYN.A", OrderLifecycleStatus.ACTIVE, "10", List.of(), null)));
        assertTrue(changes.isEmpty(), "a fresh load after a reconnect is no live change");
        assertEquals(List.of("2"), book.orders().stream().map(BrokerOrder::id).toList());
        // An identical snapshot reports nothing.
        assertTrue(book.replace(List.of(order("2", "SYN.A", OrderLifecycleStatus.ACTIVE, "10", List.of(), null))).isEmpty());
    }

    @Test void filtersByStateAndInstrument() {
        OwnOrderBook book = new OwnOrderBook();
        book.replace(List.of(
                order("open", "SYN.A", OrderLifecycleStatus.ACTIVE, "10", List.of(), null),
                order("partial", "SYN.A", OrderLifecycleStatus.ACTIVE, "10", List.of(execution("4", "10", 1)), null),
                order("filled", "SYN.B", OrderLifecycleStatus.FILLED, "5", List.of(execution("5", "10", 1)), null),
                order("canceled", "SYN.B", OrderLifecycleStatus.CANCELED, "5", List.of(), null),
                order("rejected", "SYN.B", OrderLifecycleStatus.REJECTED, "5", List.of(), null),
                order("expired", "SYN.B", OrderLifecycleStatus.EXPIRED_IMMEDIATE, "5", List.of(), null),
                order("untriggered", "SYN.C", OrderLifecycleStatus.UNTRIGGERED, "5", List.of(), null)));
        assertEquals(List.of("open", "partial", "untriggered"), ids(book.select(OrderFilter.OPEN, null)));
        assertEquals(List.of("filled", "partial"), ids(book.select(OrderFilter.EXECUTED, null)));
        assertEquals(List.of("canceled"), ids(book.select(OrderFilter.CANCELED, null)));
        assertEquals(List.of("rejected"), ids(book.select(OrderFilter.REJECTED, null)));
        assertEquals(List.of("expired"), ids(book.select(OrderFilter.EXPIRED, null)));
        assertEquals(List.of("open", "partial"), ids(book.select(OrderFilter.ALL, "SYN.A")));
        assertEquals(7, book.select(null, null).size());
    }

    private static List<String> ids(List<BrokerOrder> orders) {
        return orders.stream().map(BrokerOrder::id).sorted().toList();
    }
}
