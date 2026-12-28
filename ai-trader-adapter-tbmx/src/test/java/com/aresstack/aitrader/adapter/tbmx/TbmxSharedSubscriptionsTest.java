package com.aresstack.aitrader.adapter.tbmx;

import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class TbmxSharedSubscriptionsTest {
    @Test void sharesIdenticalTopicsAndReleasesWithLastListener() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        List<String> subscriptions = new CopyOnWriteArrayList<>();
        LinkedBlockingQueue<String> unsubscriptions = new LinkedBlockingQueue<>();
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) { }
            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) ws.send("connected");
                if (message.startsWith("sub ")) {
                    String[] parts = message.split(" ", 3);
                    subscriptions.add(parts[2]);
                    ws.send(parts[1] + " A value-" + parts[2]);
                }
                if (message.startsWith("unsub ")) unsubscriptions.add(message);
            }
            @Override public void onClose(WebSocket ws, int code, String reason, boolean remote) { }
            @Override public void onError(WebSocket ws, Exception error) { }
        };
        server.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(Map.of());
                TbmxSharedSubscriptions shared = new TbmxSharedSubscriptions(client);
                LinkedBlockingQueue<String> first = new LinkedBlockingQueue<>();
                LinkedBlockingQueue<String> second = new LinkedBlockingQueue<>();
                AutoCloseable a = shared.subscribe("T", first::add, error -> fail(error));
                assertEquals("value-T", first.poll(5, TimeUnit.SECONDS));
                AutoCloseable b = shared.subscribe("T", second::add, error -> fail(error));
                assertEquals("value-T", second.poll(5, TimeUnit.SECONDS), "late listener gets the latest value");
                AutoCloseable other = shared.subscribe("U", value -> { }, error -> fail(error));
                awaitEquals(List.of("T", "U"), subscriptions);
                assertEquals(2, shared.activeTopics());

                a.close();
                assertNull(unsubscriptions.poll(300, TimeUnit.MILLISECONDS), "stream stays open for the second listener");
                b.close();
                assertNotNull(unsubscriptions.poll(5, TimeUnit.SECONDS));
                assertEquals(1, shared.activeTopics());

                AutoCloseable again = shared.subscribe("T", value -> { }, error -> fail(error));
                awaitEquals(List.of("T", "U", "T"), subscriptions);
                again.close();
                other.close();
                assertEquals(0, shared.activeTopics());
            }
        } finally {
            server.stop(1000);
        }
    }

    @Test void asksASilentStreamAgainAndTellsListenersOnlyWhatChanged() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<String> state = new java.util.concurrent.atomic.AtomicReference<>("one");
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) { }
            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) ws.send("connected");
                if (message.startsWith("sub ")) {
                    // A server that answers once and never pushes, and completes every third request.
                    int number = asked.incrementAndGet();
                    String id = message.split(" ", 3)[1];
                    ws.send(id + " A " + state.get());
                    if (number % 3 == 0) ws.send(id + " C");
                }
            }
            @Override public void onClose(WebSocket ws, int code, String reason, boolean remote) { }
            @Override public void onError(WebSocket ws, Exception error) { }
        };
        server.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(Map.of());
                TbmxSharedSubscriptions shared = new TbmxSharedSubscriptions(client,
                        java.time.Duration.ofMillis(150), java.time.Duration.ofMillis(300));
                LinkedBlockingQueue<String> values = new LinkedBlockingQueue<>();
                AutoCloseable stream = shared.subscribe("T", values::add, error -> fail(error));
                assertEquals("one", values.poll(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (asked.get() < 4 && System.nanoTime() < deadline) Thread.sleep(20);
                assertTrue(asked.get() >= 4, "asked again while silent, also after the server completed the stream");
                assertNull(values.poll(), "the same answer is not repeated to the listeners");
                state.set("two");
                assertEquals("two", values.poll(5, TimeUnit.SECONDS), "a changed answer reaches them");
                stream.close();
                int after = asked.get();
                Thread.sleep(700);
                assertEquals(after, asked.get(), "nobody listens, nobody asks");
            }
        } finally {
            server.stop(1000);
        }
    }

    @Test void aBrokenDeltaDoesNotFreezeTheStream() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) { }
            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) ws.send("connected");
                if (message.startsWith("sub ")) {
                    String id = message.split(" ", 3)[1];
                    int number = asked.incrementAndGet();
                    ws.send(id + " A value-" + number);
                    if (number == 1) ws.send(id + " D =99");
                }
            }
            @Override public void onClose(WebSocket ws, int code, String reason, boolean remote) { }
            @Override public void onError(WebSocket ws, Exception error) { }
        };
        server.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(Map.of());
                TbmxSharedSubscriptions shared = new TbmxSharedSubscriptions(client,
                        java.time.Duration.ofMillis(150), java.time.Duration.ofSeconds(30));
                LinkedBlockingQueue<String> values = new LinkedBlockingQueue<>();
                AutoCloseable stream = shared.subscribe("T", values::add, error -> fail(error));
                assertEquals("value-1", values.poll(5, TimeUnit.SECONDS));
                assertEquals("value-2", values.poll(5, TimeUnit.SECONDS), "a fresh subscription replaces the broken one");
                stream.close();
            }
        } finally {
            server.stop(1000);
        }
    }

    @Test void aRejectedRequestReachesTheListenerInsteadOfBeingAskedForever() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) { }
            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) ws.send("connected");
                if (message.startsWith("sub ")) {
                    String[] parts = message.split(" ", 3);
                    asked.incrementAndGet();
                    // "R" is rejected by the server, "B" answers and then breaks with every delta.
                    if (parts[2].equals("R")) ws.send(parts[1] + " E {}");
                    else ws.send(parts[1] + " D =1");
                }
            }
            @Override public void onClose(WebSocket ws, int code, String reason, boolean remote) { }
            @Override public void onError(WebSocket ws, Exception error) { }
        };
        server.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(Map.of());
                TbmxSharedSubscriptions shared = new TbmxSharedSubscriptions(client,
                        java.time.Duration.ofMillis(100), java.time.Duration.ofSeconds(30));
                LinkedBlockingQueue<Throwable> errors = new LinkedBlockingQueue<>();
                shared.subscribe("R", value -> { }, errors::add);
                assertNotNull(errors.poll(5, TimeUnit.SECONDS), "a rejection is final");
                Thread.sleep(400);
                assertEquals(1, asked.get(), "and is not asked again");

                shared.subscribe("B", value -> { }, errors::add);
                assertNotNull(errors.poll(10, TimeUnit.SECONDS), "a stream that only ever fails gives up");
                assertEquals(1 + TbmxSharedSubscriptions.FAILURES_IN_A_ROW, asked.get());
            }
        } finally {
            server.stop(1000);
        }
    }

    private static void awaitEquals(List<String> expected, List<String> actual) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!expected.equals(actual) && System.nanoTime() < deadline) Thread.sleep(20);
        assertEquals(expected, List.copyOf(actual));
    }
}
