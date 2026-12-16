package com.aresstack.aitrader.adapter.tbmx;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TbmxConcurrentSnapshotTest {
    @Test void routesOutOfOrderResponsesAndClosesPendingRequests() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch pending = new CountDownLatch(1);
        List<String> ids = new ArrayList<>();
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) { }
            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) ws.send("connected");
                if (message.startsWith("sub ")) {
                    String[] parts = message.split(" ", 3);
                    if (parts[2].equals("pending")) {
                        pending.countDown();
                    } else {
                        ids.add(parts[1] + " " + parts[2]);
                        if (ids.size() == 2) {
                            for (int i = 1; i >= 0; i--) {
                                String[] item = ids.get(i).split(" ", 2);
                                ws.send(item[0] + " A " + item[1]);
                            }
                        }
                    }
                }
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
                CompletableFuture<String> first = CompletableFuture.supplyAsync(() -> client.snapshot("first"));
                CompletableFuture<String> second = CompletableFuture.supplyAsync(() -> client.snapshot("second"));
                assertEquals("first", first.get(5, TimeUnit.SECONDS));
                assertEquals("second", second.get(5, TimeUnit.SECONDS));
                CompletableFuture<String> waiting = CompletableFuture.supplyAsync(() -> client.snapshot("pending"));
                assertTrue(pending.await(5, TimeUnit.SECONDS));
                client.close();
                assertThrows(java.util.concurrent.ExecutionException.class,
                        () -> waiting.get(5, TimeUnit.SECONDS));
            }
        } finally {
            server.stop(1000);
        }
    }
}
