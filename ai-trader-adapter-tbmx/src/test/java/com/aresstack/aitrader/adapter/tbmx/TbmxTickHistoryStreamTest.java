package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Instant;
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

class TbmxTickHistoryStreamTest {
    /** A text delta appends an identical trade: it arrives without reload and is not merged away. */
    @Test void appendedTradeArrivesAsNewCompleteListAndCloseUnsubscribes() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch received = new CountDownLatch(2);
        CountDownLatch unsubscribed = new CountDownLatch(1);
        List<TickHistorySnapshot> snapshots = Collections.synchronizedList(new ArrayList<>());
        List<String> topics = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<Throwable> error = new AtomicReference<>();
        String trade = "{\"time\":1000,\"price\":10.5,\"size\":5}";
        String base = "{\"ticks\":[" + trade + "]}";
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) { }
            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) ws.send("connected");
                if (message.startsWith("sub ")) {
                    String[] parts = message.split(" ", 3);
                    topics.add(parts[2]);
                    ws.send(parts[1] + " A " + base);
                    ws.send(parts[1] + " D =" + (base.length() - 2) + "\t+," + trade + "\t=2");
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
                Listing listing = new Listing(new ListingId("SYNTH.TEST"), "SYNTH", "TEST", "", "EUR", null);
                TickHistoryRequest request = new TickHistoryRequest(Instant.parse("2026-12-17T23:00:00Z"), 2000);
                Subscription subscription = new TbmxTickHistoryPort(client).subscribe(listing, request, value -> {
                    snapshots.add(value);
                    received.countDown();
                }, error::set);
                assertTrue(received.await(5, TimeUnit.SECONDS));
                assertNull(error.get());
                assertTrue(topics.get(0).contains("\"type\":\"tickHistory\""));
                assertEquals(1, snapshots.get(0).ticks().size());
                assertEquals(2, snapshots.get(1).ticks().size());
                assertEquals(snapshots.get(1).ticks().get(0), snapshots.get(1).ticks().get(1));
                subscription.close();
                assertTrue(unsubscribed.await(5, TimeUnit.SECONDS), "closing ends the server subscription");
            }
        } finally {
            server.stop(1000);
        }
    }

    /**
     * A provider that pushes nothing: the small window of the newest trades is asked again within
     * seconds and brings the trade that came in between; the large window is not asked that soon.
     */
    @Test void asksTheSmallWindowOfASilentProviderAgainWithinSeconds() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch moved = new CountDownLatch(1);
        List<String> asked = Collections.synchronizedList(new ArrayList<>());
        List<TickHistorySnapshot> small = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<Throwable> error = new AtomicReference<>();
        String first = "{\"time\":1000,\"price\":10.5,\"size\":5}";
        String second = "{\"time\":2000,\"price\":10.6,\"size\":5}";
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) { }
            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) ws.send("connected");
                if (message.startsWith("sub ")) {
                    String[] parts = message.split(" ", 3);
                    boolean again = asked.contains(parts[2]);
                    asked.add(parts[2]);
                    ws.send(parts[1] + " A {\"ticks\":[" + first + (again ? "," + second : "") + "]}");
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
                Listing listing = new Listing(new ListingId("SYNTH.TEST"), "SYNTH", "TEST", "", "EUR", null);
                Instant start = Instant.parse("2026-12-17T23:00:00Z");
                TbmxTickHistoryPort port = new TbmxTickHistoryPort(client);
                Subscription large = port.subscribe(listing, new TickHistoryRequest(start, 2000), value -> { }, error::set);
                Subscription newest = port.subscribe(listing, new TickHistoryRequest(start, TbmxTickHistoryPort.SMALL), value -> {
                    small.add(value);
                    if (value.ticks().size() == 2) moved.countDown();
                }, error::set);
                assertTrue(moved.await(8, TimeUnit.SECONDS), "the small window was asked again");
                assertNull(error.get());
                assertEquals(1, small.get(0).ticks().size());
                assertEquals(1, asked.stream().filter(topic -> topic.contains("\"limit\":2000")).count(),
                        "the large window waits longer");
                newest.close();
                large.close();
            }
        } finally {
            server.stop(1000);
        }
    }
}
