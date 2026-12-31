package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.venue.VenueGaps;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** The venues of a warrant are its own, its issuer among them; those of the share behind it never step in. All answers are invented. */
class TbmxIssuerListingTest {
    @Test void theIssuerStandsAmongTheVenuesOfItsWarrant() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        AtomicInteger issuerAsked = new AtomicInteger();
        ObjectMapper json = new ObjectMapper();
        LoopbackServer server = new LoopbackServer() {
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
                    ws.send(parts[1] + " A " + switch (json.readTree(parts[2]).path("id").asText()) {
                        case "DEMOWARRANT" -> "{\"id\":\"DEMOWARRANT\",\"name\":\"Call\",\"exchangeIds\":[\"STG\",\"EMI\",\"OLD\"],\"cfi\":\"RWSTCA\"}";
                        case "DEMOWARRANT.STG" -> "{\"exchange\":{\"name\":\"Stuttgart\"},\"currency\":{\"id\":\"EUR\"}}";
                        // Refused at first, as it happens while the broker is busy.
                        case "DEMOWARRANT.EMI" -> issuerAsked.incrementAndGet() == 1 ? "null" : "{\"exchange\":{\"name\":\"Morgan Stanley\"},\"currency\":{\"id\":\"EUR\"}}";
                        default -> "null";
                    });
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
                Instrument warrant = new TbmxInstrumentSearchPort(client).resolve("DEMOWARRANT").orElseThrow();
                assertEquals("Optionsschein", warrant.type());
                List<Listing> venues = new TbmxListingPort(client).findListings(warrant);
                assertEquals(List.of("DEMOWARRANT.STG", "DEMOWARRANT.EMI"), venues.stream().map(venue -> venue.id().value()).toList());
                assertTrue(venues.stream().allMatch(venue -> venue.instrumentId().equals("DEMOWARRANT")));
                assertEquals("Morgan Stanley", venues.getLast().venue());
                assertTrue(DirectTrading.at(venues.getLast(), warrant.issuer()), "told from an exchange, although the broker names no issuer");
                assertEquals(List.of("OLD: gerade keine Angaben"), VenueGaps.of(warrant, venues), "a venue without details is named, not left out");
            }
        } finally {
            server.stop(1000);
        }
    }
}
