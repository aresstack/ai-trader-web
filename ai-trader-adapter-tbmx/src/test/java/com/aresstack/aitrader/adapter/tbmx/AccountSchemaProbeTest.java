package com.aresstack.aitrader.adapter.tbmx;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AccountSchemaProbeTest {
    @Test void reportsRejectedAccountRequestWithoutServerDetails() throws Exception {
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        org.java_websocket.server.WebSocketServer server = new org.java_websocket.server.WebSocketServer(
                new java.net.InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(org.java_websocket.WebSocket socket,
                                         org.java_websocket.handshake.ClientHandshake handshake) { }
            @Override public void onMessage(org.java_websocket.WebSocket socket, String message) {
                if (message.equals("connect 79")) socket.send("connected");
                if (message.startsWith("sub ")) socket.send(message.split(" ", 3)[1] + " E PRIVATE_SERVER_TEXT");
            }
            @Override public void onClose(org.java_websocket.WebSocket socket, int code, String reason, boolean remote) { }
            @Override public void onError(org.java_websocket.WebSocket socket, Exception error) { }
        };
        server.start();
        try {
            assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(
                    java.net.URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(java.util.Collections.emptyMap());
                String result = new AccountSchemaProbe(client).inspect();
                assertTrue(result.contains("vom Server abgelehnt"));
                assertFalse(result.contains("PRIVATE_SERVER_TEXT"));
            }
        } finally {
            server.stop(1000);
        }
    }

    @Test void queriesReadOnlyServicesAndReturnsOnlyShapes() throws Exception {
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        org.java_websocket.server.WebSocketServer server = new org.java_websocket.server.WebSocketServer(
                new java.net.InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(org.java_websocket.WebSocket socket,
                                         org.java_websocket.handshake.ClientHandshake handshake) { }
            @Override public void onMessage(org.java_websocket.WebSocket socket, String message) {
                if (message.equals("connect 79")) socket.send("connected");
                if (!message.startsWith("sub ")) return;
                String[] parts = message.split(" ", 3);
                String payload;
                if (parts[2].contains("accountIds")) payload = "[\"PRIVATE_ACCOUNT\"]";
                else if (parts[2].contains("portfolio")) payload = "{\"positions\":[{\"instrumentId\":\"PRIVATE_INSTRUMENT\",\"netSize\":3}]}";
                else if (parts[2].contains("cash")) payload = "[{\"amount\":100,\"currencyId\":\"EUR\"}]";
                else payload = "{\"orders\":[]}";
                socket.send(parts[1] + " A " + payload);
            }
            @Override public void onClose(org.java_websocket.WebSocket socket, int code, String reason, boolean remote) { }
            @Override public void onError(org.java_websocket.WebSocket socket, Exception error) { }
        };
        server.start();
        try {
            assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(
                    java.net.URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(java.util.Collections.emptyMap());
                String result = new AccountSchemaProbe(client).inspect();
                assertTrue(result.contains("instrumentId:string"));
                assertTrue(result.contains("amount:number"));
                assertTrue(result.contains("orders:"));
                assertFalse(result.contains("PRIVATE_ACCOUNT"));
                assertFalse(result.contains("PRIVATE_INSTRUMENT"));
                assertFalse(result.contains("100"));
            }
        } finally {
            server.stop(1000);
        }
    }

    @Test void omitsAllValuesAndUnknownPropertyNames() throws Exception {
        String result = new AccountSchemaProbe(null).shape(new ObjectMapper().readTree(
                "{\"accountId\":\"PRIVATE_VALUE\",\"PRIVATE_NAME\":123,"
                + "\"positions\":[{\"instrumentId\":\"PRIVATE_INSTRUMENT\",\"netSize\":15}]}"), 0);
        assertTrue(result.contains("accountId:string"));
        assertTrue(result.contains("netSize:number"));
        assertTrue(result.contains("<other-fields>"));
        assertFalse(result.contains("PRIVATE_VALUE"));
        assertFalse(result.contains("PRIVATE_NAME"));
        assertFalse(result.contains("PRIVATE_INSTRUMENT"));
        assertFalse(result.contains("15"));
    }
}
