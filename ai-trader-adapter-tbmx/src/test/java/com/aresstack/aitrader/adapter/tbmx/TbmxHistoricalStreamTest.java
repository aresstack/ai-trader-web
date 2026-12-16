package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.LocalDate;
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

class TbmxHistoricalStreamTest {
    @Test void deliversReconstructedAggregateSnapshotsWithoutAddingVolume() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch received = new CountDownLatch(2);
        List<HistoricalDataSnapshot> snapshots = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<Throwable> error = new AtomicReference<>();
        String prefix = "{\"aggregates\":[{\"time\":1000,\"open\":1,\"high\":2,\"low\":1,\"close\":1,\"volume\":";
        String suffix = "}]}";
        WebSocketServer server = new WebSocketServer(new InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) { }
            @Override public void onMessage(WebSocket ws, String message) {
                if (message.equals("connect 79")) ws.send("connected");
                if (message.startsWith("sub ")) {
                    String id = message.split(" ", 3)[1];
                    ws.send(id + " A " + prefix + "1" + suffix);
                    ws.send(id + " D =" + prefix.length() + "\t-1\t+2\t=" + suffix.length());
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
                HistoryRequest request = new HistoryRequest(LocalDate.of(2026, 12, 1), AggregationPeriod.FIVE_MINUTES);
                try (Subscription subscription = new TbmxHistoricalDataPort(client).subscribe(listing, request, value -> {
                    snapshots.add(value);
                    received.countDown();
                }, error::set)) {
                    assertTrue(received.await(5, TimeUnit.SECONDS));
                    assertNull(error.get());
                    assertEquals(0, snapshots.get(0).candles().get(0).volume().compareTo(BigDecimal.ONE));
                    assertEquals(0, snapshots.get(1).candles().get(0).volume().compareTo(BigDecimal.valueOf(2)));
                }
            }
        } finally {
            server.stop(1000);
        }
    }
}
