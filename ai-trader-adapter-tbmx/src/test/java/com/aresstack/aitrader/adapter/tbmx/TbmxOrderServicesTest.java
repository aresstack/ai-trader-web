package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.OrderTradingPort.ConfirmationRequiredException;
import com.aresstack.aitrader.application.port.OrderTradingPort.OrderRejectedException;
import com.aresstack.aitrader.application.port.OrderTradingPort.OrderTimeoutException;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.livetrading.AcceptanceResult;
import com.aresstack.aitrader.domain.livetrading.BankApproval;
import com.aresstack.aitrader.domain.livetrading.QuotePartner;
import com.aresstack.aitrader.domain.livetrading.QuoteRequest;
import com.aresstack.aitrader.domain.livetrading.QuoteResponse;
import com.aresstack.aitrader.domain.livetrading.TradeQuote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** The order services behind the lock, with invented answers. Nothing here reaches a broker. */
class TbmxOrderServicesTest {
    private static final Listing LISTING = new Listing(new ListingId("SYN.SYNX"), "SYN", "SYNX", "Synthetik", "EUR", BigDecimal.ONE);
    private static final AccountId ACCOUNT = new AccountId("SYNTHETIC-ACCOUNT");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-28T10:00:00Z"), ZoneOffset.UTC);
    private static final String ORDER = """
            {"structure":"single","id":"O-1","type":"buy","instrumentId":"SYN","exchangeId":"SYNX","requestPending":false,
             "executions":[],"events":[
               {"type":"request","orderState":{"status":"accepted","size":10,"mode":"limit","limit":9.5,"expiry":{"type":"gfd"}}},
               {"type":"report","orderState":{"status":"active","size":10,"mode":"limit","limit":9.5,"expiry":{"type":"gtd","value":"2027-01-15"},"aon":false}}]}""";

    /** Answers by service; records every request text that would have been written. */
    private static final class FakeChannel implements TbmxOrderChannel {
        final List<String> sent = new ArrayList<>();
        final Map<String, List<String>> answers = new HashMap<>();

        FakeChannel answer(String service, String... values) {
            answers.put(service, List.of(values));
            return this;
        }

        @Override public String snapshot(String topic) {
            sent.add(topic);
            return answers(topic).get(0);
        }

        @Override public AutoCloseable open(String topic, Consumer<String> onValue, Consumer<Throwable> onError) {
            sent.add(topic);
            answers(topic).forEach(onValue);
            return () -> { };
        }

        private List<String> answers(String topic) {
            for (Map.Entry<String, List<String>> entry : answers.entrySet()) {
                if (topic.contains("\"type\":\"" + entry.getKey() + "\"")) return entry.getValue();
            }
            return List.of();
        }

        List<String> sent(String service) {
            return sent.stream().filter(topic -> topic.startsWith("{\"type\":\"" + service + "\"")).toList();
        }
    }

    private static OrderDraft limitBuy() {
        return OrderDraft.builder(LISTING, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, new BigDecimal("10"))
                .limit(new BigDecimal("9.50")).validity(OrderDraft.Validity.GOOD_FOR_DAY).build();
    }

    @Test void requestTextsFollowTheProvidersClient() {
        assertEquals("{\"type\":\"costs\",\"token\":\"-\",\"parameters\":{\"requestType\":\"simpleCreateOrder\",\"type\":\"buy\","
                + "\"exchangeId\":\"SYNX\",\"instrumentId\":\"SYN\",\"size\":10,\"expiry\":{\"type\":\"gfd\"},\"mode\":\"limit\",\"limit\":9.5}}",
                TbmxOrderTopics.costs(limitBuy()));
        assertEquals("{\"type\":\"simpleCreateOrder\",\"token\":\"-\",\"parameters\":{\"type\":\"buy\",\"instrumentId\":\"SYN\","
                + "\"exchangeId\":\"SYNX\",\"size\":10,\"mode\":\"limit\",\"limit\":9.5,\"expiry\":{\"type\":\"gfd\"},\"aon\":false},"
                + "\"accountId\":\"SYNTHETIC-ACCOUNT\"}", TbmxOrderTopics.create(ACCOUNT, limitBuy()));
        OrderDraft stopSell = OrderDraft.builder(LISTING, OrderDraft.Side.SELL, OrderDraft.Type.STOP_LIMIT, new BigDecimal("100"))
                .limit(new BigDecimal("8")).stop(new BigDecimal("8.20")).validUntil(LocalDate.of(2027, 1, 15)).build();
        String create = TbmxOrderTopics.create(ACCOUNT, stopSell);
        assertTrue(create.contains("\"type\":\"sell\"") && create.contains("\"size\":100,\"mode\":\"stopLimit\",\"limit\":8,\"stop\":8.2"), create);
        assertTrue(create.contains("\"expiry\":{\"type\":\"gtd\",\"value\":\"2027-01-15\"}"), create);
        OrderDraft fillOrKill = OrderDraft.builder(LISTING, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, BigDecimal.ONE)
                .restriction(OrderDraft.Restriction.FILL_OR_KILL).build();
        assertTrue(TbmxOrderTopics.create(ACCOUNT, fillOrKill).contains("\"expiry\":{\"type\":\"ioc\"},\"aon\":true"));
        assertEquals("{\"type\":\"cancelOrder\",\"token\":\"-\",\"orderId\":\"O-1\"}", TbmxOrderTopics.cancel("O-1"));
        assertEquals("{\"type\":\"confirmOrder\",\"token\":\"-\",\"orderId\":\"O-1\"}", TbmxOrderTopics.confirm("O-1"));
        assertEquals("{\"type\":\"createQuoteRequest\",\"token\":\"-\",\"accountId\":\"SYNTHETIC-ACCOUNT\",\"parameters\":"
                + "{\"type\":\"sell\",\"instrumentId\":\"SYN\",\"exchangeId\":\"SYNX\",\"size\":5}}",
                TbmxOrderTopics.quoteRequest(ACCOUNT, LISTING, OrderDraft.Side.SELL, new BigDecimal("5.0")));
    }

    @Test void formsWithoutReadOffEncodingAreNeverSent() {
        OrderDraft oco = OrderDraft.builder(LISTING, OrderDraft.Side.SELL, OrderDraft.Type.OCO, BigDecimal.TEN)
                .limit(new BigDecimal("12")).stop(new BigDecimal("8")).build();
        FakeChannel channel = new FakeChannel();
        assertTrue(new TbmxOrderCostPort(channel, CLOCK).incompatibility(oco).isPresent());
        assertThrows(OrderRejectedException.class,
                () -> new TbmxOrderTradingPort(channel, Duration.ofMillis(50)).place(ACCOUNT, "r1", oco));
        assertTrue(channel.sent.isEmpty());
    }

    @Test void theRealConnectionRefusesEveryBindingServiceBeforeWriting() {
        try (TbmxSnapshotClient client = new TbmxSnapshotClient(URI.create("ws://127.0.0.1:1"))) {
            TbmxOrderTradingPort port = new TbmxOrderTradingPort(client);
            assertTrue(TbmxOrderTradingPort.locked());
            for (Runnable binding : List.<Runnable>of(() -> port.place(ACCOUNT, "r1", limitBuy()),
                    () -> port.cancel(ACCOUNT, "r2", "O-1"), () -> port.confirmHeld(ACCOUNT, "r3", "O-1"))) {
                OrderRejectedException refused = assertThrows(OrderRejectedException.class, binding::run);
                assertEquals(TbmxOrderTradingPort.LOCKED, refused.getMessage());
            }
            TbmxLiveTradingPort liveTrading = new TbmxLiveTradingPort(client, () -> ACCOUNT, Runnable::run);
            assertFalse(liveTrading.available());
            assertFalse(liveTrading.capabilities(LISTING).available());
            for (String service : List.of("createQuoteRequest", "acceptQuoteRequest")) {
                assertThrows(IllegalStateException.class, () -> client.snapshot("{\"type\":\"" + service + "\"}"));
            }
        }
    }

    @Test void costAnswerBecomesAnEstimateAndMissingAmountsStayOut() {
        FakeChannel channel = new FakeChannel().answer("costs", "{\"costs\":[]}", """
                {"costs":[{"orderType":"buy","size":10,"tradePrice":{"value":9.5,"currencyId":"EUR"},
                  "totalTradeValue":{"value":95.0,"currencyId":"EUR"},"invoiceCurrencyId":"EUR","currencyId":"EUR",
                  "buyCosts":{"elements":[{"description":"Orderentgelt","elementType":"service","balance":{"value":4.9,"currencyId":"EUR"}},
                                          {"description":"Ohne Betrag","elementType":"service"}]},
                  "holdCosts":{"elements":[{"description":"Produktkosten","elementType":"product","value":{"value":0.2,"currencyId":"USD"}}]},
                  "sellCosts":{"elements":[{"description":"Orderentgelt","elementType":"service","balance":{"value":4.9,"currencyId":"EUR"}}]}}]}""");
        List<CostEstimate> estimates = new ArrayList<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        new TbmxOrderCostPort(channel, CLOCK).estimate(limitBuy(), estimates::add, error::set);
        assertNull(error.get());
        assertEquals(1, estimates.size(), "the empty answer is the service still calculating");
        CostEstimate estimate = estimates.get(0);
        assertEquals(0, new BigDecimal("95").compareTo(estimate.tradeValue().orElseThrow()));
        assertEquals(1, estimate.items(CostEstimate.Phase.TRANSACTION).size());
        assertEquals("USD", estimate.items(CostEstimate.Phase.HOLDING).get(0).currency());
        assertEquals(1, estimate.items(CostEstimate.Phase.EXIT).size());
        assertTrue(estimate.incomplete(CostEstimate.Phase.TRANSACTION), "a component without an amount is never counted as zero");
        assertTrue(estimate.transactionCosts().isEmpty());
        assertTrue(estimate.totalAmount().isEmpty());
        assertFalse(estimate.incomplete(CostEstimate.Phase.EXIT));
        assertEquals(1, channel.sent("costs").size());
        assertTrue(channel.sent("simpleCreateOrder").isEmpty());
    }

    @Test void placedOrderIsReadBackAndFoundByItsRequest() {
        FakeChannel channel = new FakeChannel()
                .answer("simpleCreateOrder", "{\"orderId\":\"O-1\",\"progress\":[{\"status\":\"received\"}]}",
                        "{\"orderId\":\"O-1\",\"progress\":[{\"status\":\"received\"},{\"status\":\"succeeded\"}]}")
                .answer("order", ORDER);
        TbmxOrderTradingPort port = new TbmxOrderTradingPort(channel, Duration.ofSeconds(1));
        BrokerOrder order = port.place(ACCOUNT, "r1", limitBuy());
        assertEquals("O-1", order.id());
        assertEquals(OrderLifecycleStatus.ACTIVE, order.status());
        assertEquals(OrderDraft.Side.BUY, order.side());
        assertEquals("limit", order.type());
        assertEquals("gtd 2027-01-15", order.validity());
        assertEquals("O-1", port.findByRequest(ACCOUNT, "r1").orElseThrow().id());
        assertEquals(1, channel.sent("simpleCreateOrder").size());
    }

    @Test void refusalNoticeAndSilenceAreToldApart() {
        TbmxOrderTradingPort refused = new TbmxOrderTradingPort(new FakeChannel().answer("simpleCreateOrder",
                "{\"progress\":[{\"status\":\"failed\",\"message\":\"Limit außerhalb der Spanne\"}]}"), Duration.ofSeconds(1));
        assertEquals("Limit außerhalb der Spanne",
                assertThrows(OrderRejectedException.class, () -> refused.place(ACCOUNT, "r1", limitBuy())).getMessage());

        FakeChannel held = new FakeChannel().answer("simpleCreateOrder",
                "{\"orderId\":\"O-2\",\"progress\":[{\"status\":\"confirmationNeeded\",\"message\":\"Limit weit vom Kurs\"}]}")
                .answer("confirmOrder", "{\"orderId\":\"O-2\",\"progress\":[{\"status\":\"succeeded\"}]}").answer("order", "null");
        TbmxOrderTradingPort port = new TbmxOrderTradingPort(held, Duration.ofSeconds(1));
        ConfirmationRequiredException notice = assertThrows(ConfirmationRequiredException.class, () -> port.place(ACCOUNT, "r2", limitBuy()));
        assertEquals("O-2", notice.orderId());
        assertEquals("Limit weit vom Kurs", notice.getMessage());
        assertTrue(held.sent("confirmOrder").isEmpty(), "confirming is the user's step");
        assertEquals("O-2", port.confirmHeld(ACCOUNT, "r2", "O-2").id());

        FakeChannel silent = new FakeChannel().answer("simpleCreateOrder", "{\"orderId\":\"O-3\",\"progress\":[{\"status\":\"received\"}]}");
        assertThrows(OrderTimeoutException.class,
                () -> new TbmxOrderTradingPort(silent, Duration.ofMillis(50)).place(ACCOUNT, "r3", limitBuy()));
        assertEquals(1, silent.sent("simpleCreateOrder").size(), "never written a second time");
        FakeChannel unclear = new FakeChannel().answer("cancelOrder", "{\"orderId\":\"O-1\",\"progress\":[{\"status\":\"somethingNew\"}]}");
        assertThrows(OrderTimeoutException.class,
                () -> new TbmxOrderTradingPort(unclear, Duration.ofSeconds(1)).cancel(ACCOUNT, "r4", "O-1"));
    }

    @Test void changeSendsTheWholeFormWithOnlyTheRequestedValuesReplaced() {
        FakeChannel channel = new FakeChannel().answer("order", ORDER)
                .answer("changeOrder", "{\"orderId\":\"O-1\",\"progress\":[{\"status\":\"succeeded\"}]}");
        TbmxOrderTradingPort port = new TbmxOrderTradingPort(channel, Duration.ofSeconds(1));
        port.change(ACCOUNT, "r1", "O-1", new OrderChange(null, new BigDecimal("9.80"), null, null));
        assertEquals("{\"type\":\"changeOrder\",\"token\":\"-\",\"orderId\":\"O-1\",\"parameters\":{\"size\":10,\"mode\":\"limit\","
                + "\"limit\":9.8,\"expiry\":{\"type\":\"gtd\",\"value\":\"2027-01-15\"},\"aon\":false}}", channel.sent("changeOrder").get(0));
        FakeChannel unreadable = new FakeChannel().answer("order", "{\"id\":\"O-9\",\"status\":\"active\"}");
        assertThrows(OrderRejectedException.class, () -> new TbmxOrderTradingPort(unreadable, Duration.ofSeconds(1))
                .change(ACCOUNT, "r2", "O-9", new OrderChange(BigDecimal.ONE, null, null, null)));
        assertTrue(unreadable.sent("changeOrder").isEmpty());
    }

    @Test void priceRequestOffersTheSideOfTheOrderAndAcceptanceNamesTheOrder() throws Exception {
        long expiry = CLOCK.instant().plusSeconds(8).toEpochMilli();
        FakeChannel channel = new FakeChannel()
                .answer("tradeExchanges", "[{\"id\":\"OTHER\",\"createCaps\":{\"quoteRequest\":true}},{\"id\":\"SYNX\",\"createCaps\":{\"mode\":[\"limit\"],\"quoteRequest\":true}}]")
                .answer("createQuoteRequest", "{\"orderId\":\"Q-1\",\"progress\":[{\"status\":\"waiting\"}]}",
                        "{\"orderId\":\"Q-1\",\"progress\":[{\"status\":\"succeeded\"}],\"quote\":{\"bid\":{\"price\":9.4},\"ask\":{\"price\":9.6},\"expiryTime\":" + expiry + "}}")
                .answer("acceptQuoteRequest", "{\"orderId\":\"Q-1\",\"progress\":[{\"status\":\"succeeded\"}]}");
        TbmxLiveTradingPort port = new TbmxLiveTradingPort(channel, () -> ACCOUNT, CLOCK, Runnable::run, Duration.ofSeconds(1), false);
        QuotePartner partner = port.capabilities(LISTING).partners().get(0);
        QuoteResponse response = port.requestQuote(new QuoteRequest(LISTING, OrderDraft.Side.BUY, BigDecimal.TEN, partner, CLOCK.instant()))
                .get(1, TimeUnit.SECONDS);
        TradeQuote quote = ((QuoteResponse.Offered) response).quote();
        assertEquals(0, new BigDecimal("9.6").compareTo(quote.price()));
        assertEquals(Instant.ofEpochMilli(expiry), quote.validUntil());
        assertTrue(channel.sent("acceptQuoteRequest").isEmpty(), "a price request alone never trades");
        AcceptanceResult result = port.accept(quote, port.requestApproval(quote), new BankApproval(quote.quoteId(), "bestätigt"));
        assertEquals("Q-1", ((AcceptanceResult.Accepted) result).orderId());
        TbmxLiveTradingPort locked = new TbmxLiveTradingPort(channel, () -> ACCOUNT, CLOCK, Runnable::run, Duration.ofSeconds(1), true);
        assertFalse(locked.capabilities(LISTING).available());
    }
}
