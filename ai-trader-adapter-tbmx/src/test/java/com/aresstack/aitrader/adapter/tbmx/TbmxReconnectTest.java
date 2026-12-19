package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.DisconnectReason;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Simulated connection losses: classification, resume with the same login, no duplicates, no leftovers. */
class TbmxReconnectTest {
    private static final List<String> SESSION_THREADS = List.of("tbmx-heartbeat", "tbmx-response-dispatcher",
            "tbmx-subscription-callback");

    @Test
    void transportLossIsResumedWithTheSameLoginAndSubscriptionsAreRestoredOnce() throws Exception {
        try (TestServer server = new TestServer();
             TbmxSnapshotClient client = server.newClient()) {
            client.connect(Map.of("Cookie", "synthetic=1"));
            TbmxSharedSubscriptions shared = new TbmxSharedSubscriptions(client);
            List<String> values = new CopyOnWriteArrayList<>();
            AtomicInteger errors = new AtomicInteger();
            AutoCloseable first = shared.subscribe("{\"type\":\"quote\"}", values::add, error -> errors.incrementAndGet());
            await(() -> values.size() == 1);

            server.dropAll(1001);
            await(() -> !client.isConnected());
            assertEquals(DisconnectReason.TRANSPORT_ERROR, client.disconnectReason());
            await(() -> errors.get() == 1);
            assertEquals(0, shared.activeTopics(), "a failed stream must not be reused");

            client.reconnect();
            assertTrue(client.isConnected());
            assertEquals(DisconnectReason.NONE, client.disconnectReason());
            assertEquals("synthetic=1", server.cookies.get(1), "resume reuses the login headers");
            first.close();
            AutoCloseable again = shared.subscribe("{\"type\":\"quote\"}", values::add, error -> errors.incrementAndGet());
            AutoCloseable second = shared.subscribe("{\"type\":\"quote\"}", values::add, error -> errors.incrementAndGet());
            await(() -> values.size() >= 3);
            assertEquals(1, shared.activeTopics());
            assertEquals(1, server.subscriptionsOn(2), "exactly one server subscription after the resume");
            assertEquals(0, server.nonReadFrames.get(), "nothing but reads and the handshake is sent");
            again.close();
            second.close();
        }
        awaitNoSessionThreads();
    }

    @Test
    void serverEndedSessionIsNotClassifiedAsResumable() throws Exception {
        try (TestServer server = new TestServer();
             TbmxSnapshotClient client = server.newClient()) {
            client.connect(Map.of());
            server.getConnections().forEach(socket -> socket.close(1000, "Session closed by User"));
            await(() -> !client.isConnected());
            assertEquals(DisconnectReason.SERVER_CLOSED, client.disconnectReason());
            assertFalse(client.disconnectReason().resumable());
            assertTrue(client.disconnectDetail().startsWith("Vom Server beendet"));
        }
    }

    @Test
    void rejectionDuringNegotiationKeepsItsClassification() throws Exception {
        try (TestServer server = new TestServer()) {
            server.rejectNegotiation = true;
            try (TbmxSnapshotClient client = server.newClient()) {
                assertThrows(IllegalStateException.class, () -> client.connect(Map.of()));
                assertEquals(DisconnectReason.AUTHENTICATION_EXPIRED, client.disconnectReason());
            }
        }
    }

    @Test
    void deliberateCloseIsReportedAsUserRequest() throws Exception {
        try (TestServer server = new TestServer()) {
            TbmxSnapshotClient client = server.newClient();
            client.connect(Map.of());
            client.close();
            assertEquals(DisconnectReason.USER_REQUESTED, client.disconnectReason());
            assertFalse(client.isConnected());
        }
        awaitNoSessionThreads();
    }

    @Test
    void rejectedHandshakeMeansTheLoginExpired() throws Exception {
        try (ServerSocket rejecting = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            Thread responder = Thread.ofVirtual().start(() -> {
                try (Socket socket = rejecting.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                    String line;
                    while ((line = in.readLine()) != null && !line.isEmpty()) { }
                    OutputStream out = socket.getOutputStream();
                    out.write("HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                } catch (Exception ignored) { }
            });
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(
                    URI.create("ws://127.0.0.1:" + rejecting.getLocalPort()), Duration.ofSeconds(10), Duration.ofSeconds(15))) {
                assertThrows(IllegalStateException.class, () -> client.connect(Map.of()));
                assertEquals(DisconnectReason.AUTHENTICATION_EXPIRED, client.disconnectReason());
                assertFalse(client.hasLogin());
            }
            responder.join(5000);
        }
    }

    @Test
    void closeCodesAreClassified() {
        assertEquals(DisconnectReason.AUTHENTICATION_EXPIRED, SocketInbox.classifyClose(1008, ""));
        assertEquals(DisconnectReason.AUTHENTICATION_EXPIRED, SocketInbox.classifyClose(1000, "Login expired"));
        assertEquals(DisconnectReason.TRANSPORT_ERROR, SocketInbox.classifyClose(1001, ""));
        assertEquals(DisconnectReason.TRANSPORT_ERROR, SocketInbox.classifyClose(1011, ""));
        assertEquals(DisconnectReason.SERVER_CLOSED, SocketInbox.classifyClose(1000, "Session closed by User"));
    }

    private static void awaitNoSessionThreads() throws InterruptedException {
        await(() -> Thread.getAllStackTraces().keySet().stream()
                .filter(Thread::isAlive)
                .noneMatch(thread -> SESSION_THREADS.contains(thread.getName())));
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(20);
        assertTrue(condition.getAsBoolean());
    }

    private static final class TestServer extends WebSocketServer implements AutoCloseable {
        private final CountDownLatch started = new CountDownLatch(1);
        private final AtomicInteger connections = new AtomicInteger();
        private final AtomicInteger nonReadFrames = new AtomicInteger();
        private volatile boolean rejectNegotiation;
        private final Map<Integer, String> cookies = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<Integer, AtomicInteger> subscriptions = new java.util.concurrent.ConcurrentHashMap<>();

        TestServer() throws Exception {
            super(new InetSocketAddress("127.0.0.1", 0));
            start();
            assertTrue(started.await(5, TimeUnit.SECONDS));
        }

        TbmxSnapshotClient newClient() {
            return new TbmxSnapshotClient(URI.create("ws://127.0.0.1:" + getPort()),
                    Duration.ofMillis(200), Duration.ofSeconds(2));
        }

        int subscriptionsOn(int connection) {
            AtomicInteger count = subscriptions.get(connection);
            return count == null ? 0 : count.get();
        }

        void dropAll(int code) {
            getConnections().forEach(socket -> socket.close(code, ""));
        }

        @Override public void onStart() { started.countDown(); }
        @Override public void onOpen(WebSocket socket, ClientHandshake handshake) {
            int number = connections.incrementAndGet();
            socket.setAttachment(number);
            if (handshake.hasFieldValue("Cookie")) cookies.put(number, handshake.getFieldValue("Cookie"));
        }
        @Override public void onMessage(WebSocket socket, String message) {
            int number = socket.<Integer>getAttachment();
            if (message.equals("connect 79")) {
                if (rejectNegotiation) socket.close(1008, "");
                else socket.send("connected");
            } else if (message.startsWith("echo ")) socket.send(message);
            else if (message.startsWith("sub ")) {
                subscriptions.computeIfAbsent(number, key -> new AtomicInteger()).incrementAndGet();
                String id = message.split(" ")[1];
                socket.send(id + " A synthetic quote " + number);
            } else if (!message.startsWith("unsub ")) {
                nonReadFrames.incrementAndGet();
            }
        }
        @Override public void onClose(WebSocket socket, int code, String reason, boolean remote) {}
        @Override public void onError(WebSocket socket, Exception error) {}
        @Override public void close() throws InterruptedException { stop(1000); }
    }
}
