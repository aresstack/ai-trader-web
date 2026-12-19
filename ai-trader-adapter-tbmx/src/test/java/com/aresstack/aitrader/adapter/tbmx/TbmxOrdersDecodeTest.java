package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic fixture modelled on the field names of the web trader; not a recorded answer. */
class TbmxOrdersDecodeTest {
    private final TbmxAccountDataPort port = new TbmxAccountDataPort(null);

    private static String fixture() throws IOException {
        try (InputStream in = TbmxOrdersDecodeTest.class.getResourceAsStream("/fixtures/orders-synthetic.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test void decodesEmptyOrderLists() {
        assertTrue(port.decodeOrders("{\"orders\":[]}").isEmpty());
        assertTrue(port.decodeOrders("[]").isEmpty());
    }

    @Test void decodesPartialExecutionWithAllReportedFields() throws IOException {
        BrokerOrder order = port.decodeOrders(fixture()).get(0);
        assertEquals("SYN-1001", order.id());
        assertEquals("SYNTHETIC_INSTRUMENT_A", order.instrumentId());
        assertEquals("SYNX", order.exchangeId());
        assertEquals(OrderDraft.Side.BUY, order.side());
        assertEquals("limit", order.type());
        assertEquals(0, new BigDecimal("100").compareTo(order.quantity()));
        assertEquals(0, new BigDecimal("12.5").compareTo(order.limit()));
        assertNull(order.stop());
        assertEquals("gtd 2026-12-31", order.validity());
        assertEquals(OrderLifecycleStatus.ACTIVE, order.status());
        assertEquals(OrderActionState.NONE, order.actionState());
        assertEquals(0, new BigDecimal("40").compareTo(order.executedQuantity()));
        assertEquals(BrokerOrder.FillState.PARTIAL, order.fillState());
        assertEquals(2, order.executions().size());
        assertEquals(ExecutionBookingStatus.BOOKED, order.executions().get(0).bookingStatus());
        assertEquals(ExecutionBookingStatus.NOT_BOOKED, order.executions().get(1).bookingStatus());
        assertEquals(Instant.ofEpochMilli(1797584400000L), order.executions().get(0).time());
        assertEquals(Instant.parse("2026-12-18T09:05:00Z"), order.modified());
    }

    @Test void leavesMissingFieldsEmptyInsteadOfGuessing() throws IOException {
        List<BrokerOrder> orders = port.decodeOrders(fixture());
        BrokerOrder sparse = orders.get(1);
        assertEquals("1002", sparse.id());
        assertEquals(OrderDraft.Side.SELL, sparse.side());
        assertEquals(OrderLifecycleStatus.EXPIRED_IMMEDIATE, sparse.status());
        assertEquals(OrderActionState.REQUEST_PENDING, sparse.actionState());
        assertNull(sparse.instrumentId());
        assertNull(sparse.quantity());
        assertNull(sparse.validity());
        assertNull(sparse.executedQuantity());
        assertNull(sparse.created());

        BrokerOrder odd = orders.get(2);
        assertEquals(OrderLifecycleStatus.UNKNOWN, odd.status());
        assertNull(odd.side());
        assertNull(odd.quantity());
        assertTrue(odd.executions().isEmpty(), "an execution without a price is not shown with an invented one");
    }

    @Test void rejectsAnswersItCannotShow() {
        assertThrows(IllegalStateException.class, () -> port.decodeOrders("{\"positions\":[]}"));
        assertThrows(IllegalStateException.class, () -> port.decodeOrders("{\"orders\":[{\"status\":\"active\"}]}"));
        assertThrows(IllegalStateException.class, () -> port.decodeOrders("{\"orders\":[1]}"));
    }

    @Test void mapsStatusSpellings() {
        assertEquals(OrderLifecycleStatus.CANCELED, TbmxAccountDataPort.status(new com.fasterxml.jackson.databind.node.TextNode("cancelled")));
        assertEquals(OrderLifecycleStatus.FILLED, TbmxAccountDataPort.status(new com.fasterxml.jackson.databind.node.TextNode("FILLED")));
        assertEquals(OrderLifecycleStatus.UNKNOWN, TbmxAccountDataPort.status(com.fasterxml.jackson.databind.node.NullNode.getInstance()));
    }
}
