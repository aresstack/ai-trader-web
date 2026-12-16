package com.aresstack.aitrader.adapter.tbmx;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TbmxSnapshotClientTest {
    @Test
    void exchangesNativeFramesWithLocalServer() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch unsubscribed = new CountDownLatch(1);
        AtomicReference<String> request = new AtomicReference<>();
        AtomicReference<String> origin = new AtomicReference<>();
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) {
                origin.set(handshake.getFieldValue("Origin"));
            }
            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) ws.send("connected");
                if (message.startsWith("sub 2 ")) {
                    ws.send("2 A First paragraph.\n\nSecond paragraph.");
                } else if (message.startsWith("sub ")) {
                    request.set(message);
                    ws.send("1 A [{\"id\":\"n1\",\"modifiedTime\":1000,\"headline\":\"Synthetic news\",\"sourceId\":\"test\"}]"
                            .getBytes(StandardCharsets.UTF_8));
                }
                if (message.equals("unsub 1")) unsubscribed.countDown();
            }
            @Override public void onClose(WebSocket ws, int code, String reason, boolean remote) {}
            @Override public void onError(WebSocket ws, Exception error) {}
        };
        server.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(
                    URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(Map.of("Origin", "http://localhost"));
                assertTrue(client.isConnected());
                var news = new TbmxNewsPort(client).loadNews();
                assertEquals(1, news.size());
                assertEquals("Synthetic news", news.getFirst().headline());
                assertEquals("http://localhost", origin.get());
                assertEquals("sub 1 {\"type\":\"newsItems\",\"token\":\"-\"}", request.get());
                assertTrue(unsubscribed.await(5, TimeUnit.SECONDS));
                String article = new TbmxNewsArticlePort(client).loadBody(news.getFirst().id());
                assertEquals("First paragraph.\n\nSecond paragraph.", article);
            }
        } finally {
            server.stop(1000);
        }
    }
}
