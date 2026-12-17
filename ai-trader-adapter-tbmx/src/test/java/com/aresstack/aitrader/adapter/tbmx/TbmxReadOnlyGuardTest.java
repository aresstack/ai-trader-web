package com.aresstack.aitrader.adapter.tbmx;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.net.URI;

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
