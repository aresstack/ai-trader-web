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
                            case "share" -> "[\"DE000DEMO015\"]";
                            default -> "[]";
                        };
                    } else {
                        details.incrementAndGet();
                        response = switch (request.path("id").asText()) {
                            case "VALID" -> "{\"id\":\"VALID\",\"name\":\"Synthetic Index\",\"wkn\":\"SYN123\",\"exchangeIds\":[\"IX\"],\"homeSymbol\":\"SYX\",\"cfi\":\"TIXXXX\"}";
                            case "SECOND" -> "{\"id\":\"SECOND\",\"name\":\"Synthetic Fund\"}";
                            case "DE000DEMO015" -> "{\"id\":\"DE000DEMO015\",\"name\":\"Synthetic Share\"}";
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
                assertEquals(6, details.get(), "what stayed without details is asked for a second time");
                assertEquals("SYX", results.getFirst().symbol());
                assertEquals("Index", results.getFirst().type());
                assertEquals("", results.get(1).type());
                var detailed = search.find("index");
                assertEquals(4, detailed.totalHits());
                assertEquals(List.of("MISSING", "MISSING_OBJECT"), detailed.unresolvedIds());
                assertFalse(detailed.complete());
                // Resolved details are cached; only unavailable hits are requested again.
                assertEquals(10, details.get());
                assertEquals("", results.getFirst().isin(), "an id of the broker's own is no ISIN");
                assertEquals("DE000DEMO015", search.search("share").getFirst().isin(), "the id of a security is its ISIN");
                assertTrue(search.search("empty").isEmpty());
                assertThrows(IllegalStateException.class, () -> search.search("unavailable"));
            }
        } finally {
            server.stop(1000);
        }
    }

    /** The broker listed the hit itself, so its first "nothing" is not the last word. */
    @Test
    void aHitWithoutDetailsGetsASecondChance() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        Map<String, Integer> asked = new java.util.concurrent.ConcurrentHashMap<>();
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
                    if ("simpleSearch".equals(request.path("type").asText())) {
                        ws.send(parts[1] + " A [\"EMPTY\",\"SURE\",\"REFUSED\",\"ENDED\",\"NEVER\"]");
                        return;
                    }
                    String id = request.path("id").asText();
                    boolean again = asked.merge(id, 1, Integer::sum) > 1;
                    ws.send(parts[1] + (again && !id.equals("NEVER") || id.equals("SURE") ? " A {\"id\":\"" + id + "\",\"name\":\"" + id + "\"}"
                            : switch (id) {
                                case "REFUSED" -> " E {\"errorId\":\"busy\",\"errorText\":\"Synthetic refusal\"}";
                                case "ENDED" -> " C";
                                default -> " A null";
                            }));
                } catch (Exception failure) {
                    ws.close();
                }
            }
        };
        server.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(Map.of());
                var hits = new TbmxInstrumentSearchPort(client).find("anything");
                assertEquals(List.of("EMPTY", "SURE", "REFUSED", "ENDED"), hits.instruments().stream().map(i -> i.id()).toList(), "in the order of the broker");
                assertEquals(List.of("NEVER"), hits.unresolvedIds());
                assertEquals(Map.of("EMPTY", 2, "SURE", 1, "REFUSED", 2, "ENDED", 2, "NEVER", 2), asked);
            }
        } finally {
            server.stop(1000);
        }
    }

    @Test
    void theLogNamesTheReasonForMissingDetails() {
        assertEquals("leere Antwort", TbmxInstrumentSearchPort.reason(null));
        var refused = new TbmxRequestRegistry.Refused("{\"errorText\":\"Synthetic refusal\"}");
        assertEquals("TBMX-Abonnement vom Server abgelehnt.", refused.getMessage(), "the answer stays out of the message");
        assertEquals("TBMX-Abonnement vom Server abgelehnt. {\"errorText\":\"Synthetic refusal\"}", TbmxInstrumentSearchPort.reason(refused));
        assertEquals("Zeitüberschreitung beim TBMX-Abruf.", TbmxInstrumentSearchPort.reason(
                new IllegalStateException("Zeitüberschreitung beim TBMX-Abruf.", new java.util.concurrent.TimeoutException())));
        assertEquals(201, TbmxInstrumentSearchPort.reason(new TbmxRequestRegistry.Refused("x".repeat(500))).length());
    }

    /** One hit that is answered late must not hold up the others; the late answer serves the next search. */
    @Test
    void aSlowHitDoesNotHoldUpTheOthers() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch slowAsked = new CountDownLatch(1);
        List<Runnable> late = new java.util.concurrent.CopyOnWriteArrayList<>();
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
                    if ("simpleSearch".equals(request.path("type").asText())) {
                        ws.send(parts[1] + " A " + ("both".equals(request.path("text").asText()) ? "[\"SLOW\",\"FAST\"]" : "[\"SLOW\"]"));
                        return;
                    }
                    String id = request.path("id").asText();
                    Runnable answer = () -> ws.send(parts[1] + " A {\"id\":\"" + id + "\",\"name\":\"" + id + "\"}");
                    if (id.equals("FAST")) {
                        answer.run();
                    } else {
                        late.add(answer);
                        slowAsked.countDown();
                    }
                } catch (Exception failure) {
                    ws.close();
                }
            }
        };
        server.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(Map.of());
                var search = new TbmxInstrumentSearchPort(client, java.time.Duration.ofMillis(300));
                long before = System.nanoTime();
                var hits = search.find("both");
                assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - before) < 5, "waited for the slow hit");
                assertEquals(List.of("FAST"), hits.instruments().stream().map(i -> i.id()).toList());
                assertEquals(List.of("SLOW"), hits.unresolvedIds());
                assertEquals(2, hits.totalHits());

                assertTrue(slowAsked.await(5, TimeUnit.SECONDS));
                late.forEach(Runnable::run);
                long giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                List<String> ids;
                do {
                    ids = search.search("both").stream().map(i -> i.id()).toList();
                } while (ids.size() < 2 && System.nanoTime() < giveUp);
                assertEquals(List.of("SLOW", "FAST"), ids, "the late answer is kept");

                // A slow hit that is the only one is worth waiting for.
                var alone = new TbmxInstrumentSearchPort(client, java.time.Duration.ofMillis(50));
                late.clear();
                var waiting = java.util.concurrent.CompletableFuture.supplyAsync(() -> alone.search("alone"));
                while (late.isEmpty()) Thread.sleep(10);
                Thread.sleep(200);
                late.forEach(Runnable::run);
                assertEquals(List.of("SLOW"), waiting.get(5, TimeUnit.SECONDS).stream().map(i -> i.id()).toList());
            }
        } finally {
            server.stop(1000);
        }
    }
}
