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

    private static void awaitEquals(List<String> expected, List<String> actual) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!expected.equals(actual) && System.nanoTime() < deadline) Thread.sleep(20);
        assertEquals(expected, List.copyOf(actual));
    }
}
