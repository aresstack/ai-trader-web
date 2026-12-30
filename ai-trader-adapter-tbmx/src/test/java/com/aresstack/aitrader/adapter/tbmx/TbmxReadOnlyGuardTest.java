package com.aresstack.aitrader.adapter.tbmx;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TbmxReadOnlyGuardTest {
    @Test void blocksOrderLifecycleButAllowsReadsAndCostEstimates() {
        for (String type : new String[] {"simpleCreateOrder", "confirmOrder", "changeOrder", "CANCELORDER"}) {
            assertThrows(IllegalStateException.class,
                    () -> TbmxReadOnlyGuard.requireReadOnly("{\"type\":\"" + type + "\",\"token\":\"-\"}"));
        }
        assertDoesNotThrow(() -> TbmxReadOnlyGuard.requireReadOnly("{\"type\":\"ticker\",\"id\":\"A.B\"}"));
        assertDoesNotThrow(() -> TbmxReadOnlyGuard.requireReadOnly(
                "{\"type\":\"costs\",\"parameters\":{\"requestType\":\"simpleCreateOrder\"}}"));
        assertDoesNotThrow(() -> TbmxReadOnlyGuard.requireReadOnly("not json"));
        assertDoesNotThrow(() -> TbmxReadOnlyGuard.requireReadOnly("{\"id\":1}"));
        assertThrows(IllegalStateException.class,
                () -> TbmxReadOnlyGuard.requireReadOnly(" {\"token\":\"-\", \"type\" : \"confirmOrder\"} "));
    }

    @Test void aServiceThatDoesSomethingIsRefusedEvenIfNobodyWroteItDown() {
        for (String type : List.of("createQuoteRequest", "acceptQuoteRequest", "createOrder", "modifyOrder", "placeOrder", "submitOrder",
                "deleteOrder", "updateOrder", "executeTrade", "order-cancel", "sellPosition")) {
            assertTrue(TbmxReadOnlyGuard.locked(type), type);
            assertThrows(IllegalStateException.class, () -> TbmxReadOnlyGuard.requireReadOnlyMessage("sub 4 {\"type\":\"" + type + "\"}"), type);
        }
    }

    @Test void everythingTheProgramReadsGetsThrough() {
        for (String type : List.of("accountIds", "portfolio", "cash", "orders", "order", "costs", "ticker", "instrument", "instrumentExchange",
                "tradeExchanges", "simpleSearch", "aggregateHistory", "tickHistory", "newsItems", "newsBody")) {
            assertFalse(TbmxReadOnlyGuard.locked(type), type);
            assertDoesNotThrow(() -> TbmxReadOnlyGuard.requireReadOnlyMessage("sub 4 {\"type\":\"" + type + "\"}"), type);
        }
        assertDoesNotThrow(() -> TbmxReadOnlyGuard.requireReadOnlyMessage("connect 79"));
        assertDoesNotThrow(() -> TbmxReadOnlyGuard.requireReadOnlyMessage("unsub 4"));
    }

    @Test void clientRefusesOrderTopicsBeforeSending() {
        try (TbmxSnapshotClient client = new TbmxSnapshotClient(URI.create("ws://127.0.0.1:1"))) {
            // The guard runs before the connection check, so no frame can leave the client.
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> client.snapshot("{\"type\":\"simpleCreateOrder\"}"));
            assertTrue(failure.getMessage().contains("gesperrt"));
            assertThrows(IllegalStateException.class,
                    () -> client.subscribe("{\"type\":\"cancelOrder\"}", value -> { }, error -> { }));
        }
    }
}
