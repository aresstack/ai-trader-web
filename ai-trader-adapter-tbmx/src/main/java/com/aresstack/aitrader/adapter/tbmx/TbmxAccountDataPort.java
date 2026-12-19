package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class TbmxAccountDataPort implements AccountDataPort {
    private final TbmxSnapshotClient client;
    private final ObjectMapper json = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    public TbmxAccountDataPort(TbmxSnapshotClient client) { this.client = client; }

    @Override public List<AccountId> accounts() {
        return decodeAccounts(client.snapshot(topic("accountIds", null)));
    }

    @Override public AccountPortfolio portfolio(AccountId account) {
        return decodePortfolio(client.snapshot(topic("portfolio", account)));
    }

    @Override public List<AccountCash> cash(AccountId account) {
        return decodeCash(client.snapshot(topic("cash", account)));
    }

    @Override public com.aresstack.aitrader.application.port.Subscription subscribePortfolio(
            AccountId account, java.util.function.Consumer<AccountPortfolio> onValue,
            java.util.function.Consumer<Throwable> onError) {
        TbmxLiveSubscription subscription = client.subscribe(topic("portfolio", account),
                payload -> onValue.accept(decodePortfolio(payload)), onError);
        return subscription::close;
    }

    @Override public com.aresstack.aitrader.application.port.Subscription subscribeCash(
            AccountId account, java.util.function.Consumer<List<AccountCash>> onValue,
            java.util.function.Consumer<Throwable> onError) {
        TbmxLiveSubscription subscription = client.subscribe(topic("cash", account),
                payload -> onValue.accept(decodeCash(payload)), onError);
        return subscription::close;
    }

    @Override public List<BrokerOrder> orders(AccountId account) {
        return decodeOrders(client.snapshot(topic("orders", account)));
    }

    @Override public com.aresstack.aitrader.application.port.Subscription subscribeOrders(
            AccountId account, java.util.function.Consumer<List<BrokerOrder>> onValue,
            java.util.function.Consumer<Throwable> onError) {
        TbmxLiveSubscription subscription = client.subscribe(topic("orders", account),
                payload -> onValue.accept(decodeOrders(payload)), onError);
        return subscription::close;
    }

    private String topic(String service, AccountId account) {
        com.fasterxml.jackson.databind.node.ObjectNode request = json.createObjectNode()
                .put("type", service).put("token", "-");
        if (account != null) request.put("accountId", account.value());
        return request.toString();
    }

    List<AccountId> decodeAccounts(String payload) {
        JsonNode root = parse(payload);
        if (!root.isArray()) throw new IllegalStateException("Ungültige Kontenliste.");
        List<AccountId> accounts = new ArrayList<AccountId>();
        for (JsonNode node : root) {
            if (!node.isTextual() || node.textValue().trim().isEmpty()) {
                throw new IllegalStateException("Unbekanntes Format in der Kontenliste.");
            }
            accounts.add(new AccountId(node.textValue()));
        }
        return Collections.unmodifiableList(accounts);
    }

    AccountPortfolio decodePortfolio(String payload) {
        JsonNode root = parse(payload);
        if (!root.isObject() || !root.path("positions").isArray()) {
            throw new IllegalStateException("Ungültige Depotantwort.");
        }
        List<AccountPosition> positions = new ArrayList<AccountPosition>();
        for (JsonNode item : root.path("positions")) {
            if (!item.isObject()) throw new IllegalStateException("Unbekanntes Format einer Depotposition.");
            positions.add(new AccountPosition(text(item.path("instrumentId")), number(item.path("netSize")),
                    number(item.path("unrealisedAverageCost")), number(item.path("netValue"))));
        }
        return new AccountPortfolio(number(root.path("netValue")), "EUR", positions);
    }

    List<AccountCash> decodeCash(String payload) {
        JsonNode root = parse(payload);
        if (!root.isArray()) throw new IllegalStateException("Ungültige Guthabenantwort.");
        List<AccountCash> balances = new ArrayList<AccountCash>();
        for (JsonNode item : root) {
            if (!item.isObject()) throw new IllegalStateException("Unbekanntes Format eines Guthabens.");
            balances.add(new AccountCash(text(item.path("currencyId")), number(item.path("amount"))));
        }
        return Collections.unmodifiableList(balances);
    }

    /**
     * Decode the {@code orders} service. The schema of a non-empty answer is not confirmed with a
     * real order yet (see docs/analysis/2026-12-19-own-orders.md); the field names follow the
     * static analysis of the web trader. Fields that are missing or have another type stay empty
     * instead of being guessed; an order without an id cannot be shown and fails the answer.
     */
    List<BrokerOrder> decodeOrders(String payload) {
        JsonNode root = parse(payload);
        JsonNode list = root.isArray() ? root : root.path("orders");
        if (!list.isArray()) throw new IllegalStateException("Ungültige Orderantwort.");
        List<BrokerOrder> orders = new ArrayList<BrokerOrder>();
        for (JsonNode item : list) {
            if (!item.isObject()) throw new IllegalStateException("Unbekanntes Format einer Order.");
            String id = identifier(item.has("id") ? item.path("id") : item.path("orderId"));
            if (id == null) throw new IllegalStateException("Ungültige Order ohne Kennung.");
            List<OrderExecution> executions = new ArrayList<OrderExecution>();
            for (JsonNode execution : item.path("executions")) {
                if (!execution.isObject()) continue;
                BigDecimal size = number(execution.has("size") ? execution.path("size") : execution.path("quantity"));
                BigDecimal price = number(execution.path("price"));
                if (size == null || price == null) continue;
                executions.add(new OrderExecution(size, price, time(execution.path("time")), booking(execution.path("booked"))));
            }
            orders.add(new BrokerOrder(id, identifier(item.path("instrumentId")), identifier(item.path("exchangeId")),
                    side(item.path("side")), text(item.path("type")),
                    number(item.has("size") ? item.path("size") : item.path("quantity")),
                    number(item.path("limit")), number(item.path("stop")), validity(item.path("expiry")),
                    status(item.path("status")), action(item.path("requestPending")),
                    number(item.path("totalExecutedSize")), executions,
                    time(item.path("createdTime")), time(item.path("modifiedTime"))));
        }
        return Collections.unmodifiableList(orders);
    }

    static OrderLifecycleStatus status(JsonNode node) {
        if (!node.isTextual()) return OrderLifecycleStatus.UNKNOWN;
        String value = node.textValue().trim().replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
        if (value.equals("CANCELLED")) value = "CANCELED";
        try {
            return OrderLifecycleStatus.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return OrderLifecycleStatus.UNKNOWN;
        }
    }

    private static OrderDraft.Side side(JsonNode node) {
        if (!node.isTextual()) return null;
        String value = node.textValue().trim().toUpperCase(Locale.ROOT);
        if (value.equals("BUY")) return OrderDraft.Side.BUY;
        if (value.equals("SELL")) return OrderDraft.Side.SELL;
        return null;
    }

    private static OrderActionState action(JsonNode node) {
        if (!node.isBoolean()) return node.isMissingNode() ? OrderActionState.NONE : OrderActionState.UNKNOWN;
        return node.booleanValue() ? OrderActionState.REQUEST_PENDING : OrderActionState.NONE;
    }

    private static ExecutionBookingStatus booking(JsonNode node) {
        if (!node.isBoolean()) return ExecutionBookingStatus.UNKNOWN;
        return node.booleanValue() ? ExecutionBookingStatus.BOOKED : ExecutionBookingStatus.NOT_BOOKED;
    }

    /** Validity as text: a keyword, a date, or a type with a date. */
    private static String validity(JsonNode node) {
        if (node.isTextual()) return node.textValue().trim().isEmpty() ? null : node.textValue();
        if (node.isObject()) {
            String type = node.path("type").isTextual() ? node.path("type").textValue() : null;
            Instant until = time(node.path("time"));
            String date = node.path("date").isTextual() ? node.path("date").textValue()
                    : until == null ? null : until.toString();
            if (type == null) return date;
            return date == null ? type : type + " " + date;
        }
        return null;
    }

    /** Epoch milliseconds or ISO-8601; anything else is unknown. */
    static Instant time(JsonNode node) {
        if (node.isIntegralNumber()) return Instant.ofEpochMilli(node.longValue());
        if (node.isTextual()) {
            try {
                return Instant.parse(node.textValue());
            } catch (DateTimeParseException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String identifier(JsonNode node) {
        if (node.isTextual()) return node.textValue().trim().isEmpty() ? null : node.textValue();
        if (node.isIntegralNumber()) return node.asText();
        return null;
    }

    private JsonNode parse(String payload) {
        try {
            JsonNode result = json.readTree(payload);
            if (result == null) throw new IllegalStateException("Leere Bankantwort.");
            return result;
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Bankantwort konnte nicht gelesen werden.");
        }
    }

    private static BigDecimal number(JsonNode node) { return node.isNumber() ? node.decimalValue() : null; }
    private static String text(JsonNode node) { return node.isTextual() ? node.textValue() : null; }
}
