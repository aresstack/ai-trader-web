package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.OrderTradingPort.OrderRejectedException;
import com.aresstack.aitrader.application.practice.BankOrdersOnly;
import com.aresstack.aitrader.application.trading.ManageOrders;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.application.trading.TradingGate;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.livetrading.BankApproval;
import com.aresstack.aitrader.domain.livetrading.QuotePartner;
import com.aresstack.aitrader.domain.livetrading.QuoteRequest;
import com.aresstack.aitrader.domain.livetrading.TradeQuote;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The proof on the wire: a server on this computer stands in for the bank and writes down every message of a real
 * connection. What is read arrives there; no binding service ever does, whichever way it is called.
 */
class NoOrderReachesTheBankTest {
    private static final Listing LISTING = new Listing(new ListingId("SYN.SYNX"), "SYN", "SYNX", "Synthetik", "EUR", BigDecimal.ONE);
    private static final AccountId ACCOUNT = new AccountId("SYNTHETIC-ACCOUNT");
    private static final String ORDER = "{\"structure\":\"single\",\"id\":\"O-1\",\"type\":\"buy\",\"instrumentId\":\"SYN\",\"exchangeId\":\"SYNX\","
            + "\"requestPending\":false,\"executions\":[],\"events\":[{\"type\":\"report\",\"orderState\":{\"status\":\"active\",\"size\":10,"
            + "\"mode\":\"limit\",\"limit\":9.5,\"expiry\":{\"type\":\"gfd\"}}}]}";

    private final List<String> received = new CopyOnWriteArrayList<>();
    private LoopbackServer bank;
    private TbmxSnapshotClient client;

    @BeforeEach void connect() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        bank = new LoopbackServer() {
            @Override public void onStart() { started.countDown(); }
            @Override public void onOpen(WebSocket ws, ClientHandshake handshake) { }
            @Override public void onMessage(WebSocket ws, String message) {
                received.add(message);
                if (message.startsWith("connect ")) ws.send("connected");
                else if (message.startsWith("sub ")) ws.send(message.split(" ")[1] + " A " + (service(message).equals("order") ? ORDER : "[]"));
            }
            @Override public void onClose(WebSocket ws, int code, String reason, boolean remote) { }
            @Override public void onError(WebSocket ws, Exception error) { }
        };
        bank.start();
        assertTrue(started.await(5, TimeUnit.SECONDS));
        client = new TbmxSnapshotClient(URI.create("ws://127.0.0.1:" + bank.getPort()));
        client.connect(Map.of("Origin", "http://localhost"));
    }

    @AfterEach void disconnect() throws Exception {
        client.close();
        bank.stop(1000);
    }

    /** The service a message asks for; empty for one without. */
    private static String service(String message) {
        int topic = message.indexOf('{');
        try {
            return topic < 0 ? "" : new ObjectMapper().readTree(message.substring(topic)).path("type").asText();
        } catch (Exception unreadable) {
            throw new AssertionError(message, unreadable);
        }
    }

    private List<String> asked() {
        return received.stream().map(NoOrderReachesTheBankTest::service).filter(service -> !service.isEmpty()).toList();
    }

    private static OrderDraft limitBuy() {
        return OrderDraft.builder(LISTING, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, new BigDecimal("10")).limit(new BigDecimal("9.50")).build();
    }

    private static OrderChange higher() {
        return new OrderChange(null, new BigDecimal("9.60"), null, null);
    }

    @Test void placingChangingCancellingAndConfirmingEndBeforeTheWire() {
        TbmxOrderTradingPort orders = new TbmxOrderTradingPort(client);
        for (Runnable binding : List.<Runnable>of(() -> orders.place(ACCOUNT, "r1", limitBuy()), () -> orders.change(ACCOUNT, "r2", "O-1", higher()),
                () -> orders.cancel(ACCOUNT, "r3", "O-1"), () -> orders.confirmHeld(ACCOUNT, "r4", "O-1"))) {
            assertEquals(TbmxOrderTradingPort.LOCKED, assertThrows(OrderRejectedException.class, binding::run).getMessage());
        }
        new TbmxNewsPort(client).loadNews();
        // A change first reads the order; that and the news arrive, so the server does write everything down.
        assertEquals(List.of("order", "newsItems"), asked());
    }

    @Test void aPriceRequestAndTradingAtItsPriceEndBeforeTheWire() {
        TbmxLiveTradingPort trading = new TbmxLiveTradingPort(client, () -> ACCOUNT, Runnable::run);
        QuotePartner partner = new QuotePartner("SYNX", "Synthetik");
        Instant now = Instant.now();
        CompletableFuture<?> request = trading.requestQuote(new QuoteRequest(LISTING, OrderDraft.Side.BUY, BigDecimal.TEN, partner, now)).toCompletableFuture();
        assertTrue(request.isCompletedExceptionally());
        TradeQuote quote = new TradeQuote("Q-1", partner, BigDecimal.TEN, "EUR", BigDecimal.TEN, now, now.plusSeconds(60));
        assertThrows(IllegalStateException.class, () -> trading.accept(quote, trading.requestApproval(quote), new BankApproval("Q-1", "ja")));
        new TbmxNewsPort(client).loadNews();
        assertEquals(List.of("newsItems"), asked());
    }

    @Test void noTextOfABindingServiceGetsThroughAsARequestOrAsAStream() {
        var parameters = new TbmxOrderTradingPort(client).changedForm("O-1", higher());
        List<String> binding = List.of(TbmxOrderTopics.create(ACCOUNT, limitBuy()), TbmxOrderTopics.change("O-1", parameters), TbmxOrderTopics.cancel("O-1"),
                TbmxOrderTopics.confirm("O-1"), TbmxOrderTopics.quoteRequest(ACCOUNT, LISTING, OrderDraft.Side.SELL, BigDecimal.ONE), TbmxOrderTopics.acceptQuote("O-1"));
        for (String topic : binding) {
            assertThrows(IllegalStateException.class, () -> client.snapshot(topic), topic);
            assertThrows(IllegalStateException.class, () -> client.subscribe(topic, value -> { }, failure -> { }), topic);
        }
        new TbmxNewsPort(client).loadNews();
        assertEquals(List.of("order", "newsItems"), asked());
    }

    /** The two locks do not lean on each other: with the gate of the order desk open the connection still sends nothing. */
    @Test void evenAnOpenOrderDeskSendsNothingOverARealConnection() {
        TradingGate open = new TradingGate();
        open.enable("Test");
        ManageOrders desk = new ManageOrders(new BankOrdersOnly(new TbmxOrderTradingPort(client)), open, Clock.systemUTC());
        OrderSubmission placed = desk.confirm(desk.previewPlace(ACCOUNT, limitBuy(), null, List.of()));
        assertEquals(OrderSubmission.Outcome.REJECTED, placed.outcome());
        assertEquals(TbmxOrderTradingPort.LOCKED, placed.message());
        OrderSubmission cancelled = desk.confirm(desk.previewCancel(ACCOUNT, "O-1"));
        assertEquals(OrderSubmission.Outcome.REJECTED, cancelled.outcome());
        assertTrue(asked().stream().allMatch("order"::equals), asked().toString());
    }
}
