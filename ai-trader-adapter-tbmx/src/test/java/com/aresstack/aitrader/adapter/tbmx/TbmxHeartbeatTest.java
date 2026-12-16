package com.aresstack.aitrader.adapter.tbmx;

import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TbmxHeartbeatTest {
    @Test
    void exchangesEchoWhileIdleAndKeepsSnapshotsIndependent() throws Exception {
        try (TestServer server = new TestServer(true);
             TbmxSnapshotClient client = server.newClient()) {
            client.connect(Map.of());
            assertTrue(server.probes.await(4, TimeUnit.SECONDS));
            assertTrue(client.isConnected());
            assertEquals("synthetic snapshot", client.snapshot("{}"));
            assertTrue(client.isConnected());
        }
    }

    @Test
    void detectsMissingEchoWithoutReconnecting() throws Exception {
        try (TestServer server = new TestServer(false);
             TbmxSnapshotClient client = server.newClient()) {
            client.connect(Map.of());
            await(() -> !client.isConnected());
            assertTrue(client.disconnectDetail().contains("TBMX-Latenzprobe"));
            assertTrue(client.disconnectDetail().contains("Verbindungsdauer"));
            assertEquals(1, server.connections.get());
        }
    }

    @Test
    void reportsRemoteCloseCodeWithoutLoggingRemoteText() throws Exception {
        try (TestServer server = new TestServer(true);
             TbmxSnapshotClient client = server.newClient()) {
            client.connect(Map.of());
            server.getConnections().forEach(socket -> socket.close(1008, "synthetic-private-text"));
            await(() -> !client.isConnected());
            assertTrue(client.disconnectDetail().contains("1008"));
            assertFalse(client.disconnectDetail().contains("synthetic-private-text"));
            assertEquals(1, server.connections.get());
        }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(20);
        assertTrue(condition.getAsBoolean());
    }

    private static final class TestServer extends WebSocketServer implements AutoCloseable {
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch probes = new CountDownLatch(3);
        private final java.util.concurrent.atomic.AtomicInteger connections = new java.util.concurrent.atomic.AtomicInteger();
        private final boolean answerEcho;

        TestServer(boolean answerEcho) throws Exception {
            super(new InetSocketAddress("127.0.0.1", 0));
            this.answerEcho = answerEcho;
            start();
            assertTrue(started.await(5, TimeUnit.SECONDS));
        }

        TbmxSnapshotClient newClient() {
            return new TbmxSnapshotClient(URI.create("ws://127.0.0.1:" + getPort()),
                    Duration.ofMillis(100), Duration.ofMillis(700));
        }

        @Override public void onStart() { started.countDown(); }
        @Override public void onOpen(WebSocket socket, ClientHandshake handshake) {
            connections.incrementAndGet();
        }
        @Override public void onMessage(WebSocket socket, String message) {
            if (message.equals("connect 79")) socket.send("connected");
            else if (message.startsWith("echo ")) {
                probes.countDown();
                if (answerEcho) socket.send(message);
            } else if (message.startsWith("sub ")) {
                socket.send("1 A synthetic snapshot");
            }
        }
        @Override public void onClose(WebSocket socket, int code, String reason, boolean remote) {}
        @Override public void onError(WebSocket socket, Exception error) {}
        @Override public void close() throws InterruptedException { stop(1000); }
    }
}
