package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class TbmxAccountDataPortTest {
    private final TbmxAccountDataPort port = new TbmxAccountDataPort(null);

    @Test void fetchesAccountPortfolioAndCashThroughOneConnection() throws Exception {
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        org.java_websocket.server.WebSocketServer server = new org.java_websocket.server.WebSocketServer(
                new java.net.InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(org.java_websocket.WebSocket socket,
                                         org.java_websocket.handshake.ClientHandshake handshake) { }
            @Override public void onMessage(org.java_websocket.WebSocket socket, String message) {
                if (message.equals("connect 79")) socket.send("connected");
                if (!message.startsWith("sub ")) return;
                String[] parts = message.split(" ", 3);
                String payload;
                if (parts[2].contains("accountIds")) payload = "[\"SYNTHETIC_ACCOUNT\"]";
                else if (parts[2].contains("portfolio")) payload = "{\"netValue\":25,\"positions\":[]}";
                else payload = "[{\"currencyId\":\"EUR\",\"amount\":50}]";
                socket.send(parts[1] + " A " + payload);
            }
            @Override public void onClose(org.java_websocket.WebSocket socket, int code, String reason, boolean remote) { }
            @Override public void onError(org.java_websocket.WebSocket socket, Exception error) { }
        };
        server.start();
        try {
            assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(
                    java.net.URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(java.util.Collections.emptyMap());
                TbmxAccountDataPort live = new TbmxAccountDataPort(client);
                AccountId account = live.accounts().get(0);
                assertEquals(0, BigDecimal.valueOf(25).compareTo(live.portfolio(account).netValue()));
                assertEquals(0, BigDecimal.valueOf(50).compareTo(live.cash(account).get(0).amount()));
            }
        } finally {
            server.stop(1000);
        }
    }

    @Test void streamsCashSnapshotsAndDeltas() throws Exception {
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch received = new java.util.concurrent.CountDownLatch(2);
        java.util.List<BigDecimal> values = java.util.Collections.synchronizedList(new java.util.ArrayList<BigDecimal>());
        String prefix = "[{\"currencyId\":\"EUR\",\"amount\":";
        String suffix = "}]";
        org.java_websocket.server.WebSocketServer server = new org.java_websocket.server.WebSocketServer(
                new java.net.InetSocketAddress("127.0.0.1", 0)) {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(org.java_websocket.WebSocket socket,
                                         org.java_websocket.handshake.ClientHandshake handshake) { }
            @Override public void onMessage(org.java_websocket.WebSocket socket, String message) {
                if (message.equals("connect 79")) socket.send("connected");
                if (!message.startsWith("sub ")) return;
                String id = message.split(" ", 3)[1];
                socket.send(id + " A " + prefix + "1" + suffix);
                socket.send(id + " D =" + prefix.length() + "\t-1\t+2\t=" + suffix.length());
            }
            @Override public void onClose(org.java_websocket.WebSocket socket, int code, String reason, boolean remote) { }
            @Override public void onError(org.java_websocket.WebSocket socket, Exception error) { }
        };
        server.start();
        try {
            assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            try (TbmxSnapshotClient client = new TbmxSnapshotClient(
                    java.net.URI.create("ws://127.0.0.1:" + server.getPort()))) {
                client.connect(java.util.Collections.emptyMap());
                try (com.aresstack.aitrader.application.port.Subscription subscription =
                             new TbmxAccountDataPort(client).subscribeCash(new AccountId("SYNTHETIC"),
                                     cash -> { values.add(cash.get(0).amount()); received.countDown(); },
                                     error -> fail(error))) {
                    assertTrue(received.await(5, java.util.concurrent.TimeUnit.SECONDS));
                    assertEquals(0, BigDecimal.ONE.compareTo(values.get(0)));
                    assertEquals(0, BigDecimal.valueOf(2).compareTo(values.get(1)));
                }
            }
        } finally {
            server.stop(1000);
        }
    }

    @Test void decodesAccountAndCashWithoutInventingAmounts() {
        List<AccountId> accounts = port.decodeAccounts("[\"SYNTHETIC_ACCOUNT\"]");
        assertEquals(1, accounts.size());
        assertFalse(accounts.get(0).toString().contains("SYNTHETIC_ACCOUNT"));
        List<AccountCash> cash = port.decodeCash("[{\"currencyId\":\"EUR\",\"amount\":123.456},{\"currencyId\":\"USD\"}]");
        assertEquals(0, new BigDecimal("123.456").compareTo(cash.get(0).amount()));
        assertNull(cash.get(1).amount());
        assertThrows(IllegalStateException.class, () -> port.decodeCash("{}"));
    }

    @Test void decodesVerifiedPortfolioShapeAndPreservesMissingFields() {
        AccountPortfolio empty = port.decodePortfolio("{\"netValue\":0,\"positions\":[]}");
        assertEquals(0, BigDecimal.ZERO.compareTo(empty.netValue()));
        assertEquals("EUR", empty.currency());
        assertTrue(empty.positions().isEmpty());
        AccountPortfolio partial = port.decodePortfolio(
                "{\"positions\":[{\"instrumentId\":\"SYNTH\",\"netSize\":2.5}]}");
        assertNull(partial.netValue());
        assertEquals(0, new BigDecimal("2.5").compareTo(partial.positions().get(0).quantity()));
        assertNull(partial.positions().get(0).averageCost());
        assertThrows(IllegalStateException.class, () -> port.decodePortfolio("{}"));
    }
}
