package com.aresstack.aitrader.adapter.tbmx;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TbmxLiveSubscriptionTest {
    @Test void reportsDeltaWithoutBasis() throws Exception {
        CountDownLatch failed = new CountDownLatch(1);
        CountDownLatch unsubscribed = new CountDownLatch(1);
        AtomicReference<Throwable> error = new AtomicReference<>();
        TbmxLiveSubscription stream = new TbmxLiveSubscription(value -> fail("Unexpected value"),
                failure -> { error.set(failure); failed.countDown(); }, unsubscribed::countDown);
        stream.accept(new TbmxFrames(1, "D", "=1"));
        assertTrue(failed.await(5, TimeUnit.SECONDS));
        assertTrue(unsubscribed.await(5, TimeUnit.SECONDS));
        assertTrue(error.get() instanceof IllegalStateException);
    }

    @Test void reconstructsUpdatesAndUnsubscribes() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch updates = new CountDownLatch(2);
        CountDownLatch unsubscribed = new CountDownLatch(1);
        List<String> values = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<Throwable> error = new AtomicReference<>();
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) { }
            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) ws.send("connected");
                if (message.startsWith("sub ")) {
                    String id = message.split(" ", 3)[1];
                    ws.send(id + " A abc");
                    ws.send(id + " D =1\t-1\t+X\t=1");
                }
                if (message.startsWith("unsub ")) unsubscribed.countDown();
            }
            @Override public void onClose(WebSocket ws, int code, String reason, boolean remote) { }
            @Override public void onError(WebSocket ws, Exception error) { }
        };
        server.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(
                    URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(Map.of());
                try (TbmxLiveSubscription subscription = client.subscribe("synthetic", value -> {
                    values.add(value);
                    updates.countDown();
                }, error::set)) {
                    assertTrue(updates.await(5, TimeUnit.SECONDS));
                    assertEquals(List.of("abc", "aXc"), values);
                    assertNull(error.get());
                }
                assertTrue(unsubscribed.await(5, TimeUnit.SECONDS));
            }
        } finally {
            server.stop(1000);
        }
    }
}
