package com.aresstack.aitrader.adapter.tbmx;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TbmxInstrumentSearchPortTest {
    @Test
    void keepsValidResultsAfterUnavailableInstrumentDetails() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        AtomicInteger details = new AtomicInteger();
        ObjectMapper json = new ObjectMapper();
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) {}
            @Override public void onClose(WebSocket ws, int code, String reason, boolean remote) {}
            @Override public void onError(WebSocket ws, Exception error) {}

            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) {
                    ws.send("connected");
                    return;
                }
                if (!message.startsWith("sub ")) return;
                String[] parts = message.split(" ", 3);
                try {
                    var request = json.readTree(parts[2]);
                    String response;
                    if ("simpleSearch".equals(request.path("type").asText())) {
                        response = switch (request.path("text").asText()) {
                            case "index" -> "[\"MISSING\",\"VALID\",\"MISSING_OBJECT\",\"SECOND\"]";
                            case "unavailable" -> "[\"MISSING\"]";
                            default -> "[]";
                        };
                    } else {
                        details.incrementAndGet();
                        response = switch (request.path("id").asText()) {
                            case "VALID" -> "{\"id\":\"VALID\",\"name\":\"Synthetic Index\",\"wkn\":\"SYN123\",\"exchangeIds\":[\"IX\"],\"homeSymbol\":\"SYX\",\"cfi\":\"TIXXXX\"}";
                            case "SECOND" -> "{\"id\":\"SECOND\",\"name\":\"Synthetic Fund\"}";
                            case "MISSING_OBJECT" -> "{}";
                            default -> "null";
                        };
                    }
                    ws.send(parts[1] + " A " + response);
                } catch (Exception failure) {
                    ws.close();
                }
            }
        };
        server.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(
                    URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(Map.of());
                var search = new TbmxInstrumentSearchPort(client);
                var results = search.search("index");
                assertEquals(List.of("VALID", "SECOND"), results.stream().map(i -> i.id()).toList());
                assertEquals("SYN123", results.getFirst().wkn());
                assertEquals(List.of("IX"), results.getFirst().exchangeIds());
                assertEquals(4, details.get());
                assertEquals("SYX", results.getFirst().symbol());
                assertEquals("Index", results.getFirst().type());
                assertEquals("", results.get(1).type());
                var detailed = search.find("index");
                assertEquals(4, detailed.totalHits());
                assertEquals(List.of("MISSING", "MISSING_OBJECT"), detailed.unresolvedIds());
                assertFalse(detailed.complete());
                // Resolved details are cached; only unavailable hits are requested again.
                assertEquals(6, details.get());
                assertTrue(search.search("empty").isEmpty());
                assertThrows(IllegalStateException.class, () -> search.search("unavailable"));
            }
        } finally {
            server.stop(1000);
        }
    }
}
