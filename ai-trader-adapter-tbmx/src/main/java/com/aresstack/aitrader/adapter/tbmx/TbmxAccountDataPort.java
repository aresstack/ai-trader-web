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
            if (item.path("legs").isArray()) {
                // A pair of orders: each leg is shown as its own order, with what the pair states for both.
                for (JsonNode leg : item.path("legs")) {
                    if (leg.isObject()) orders.add(decodeOrder(leg, item));
                }
            } else {
                orders.add(decodeOrder(item, null));
            }
        }
        return Collections.unmodifiableList(orders);
    }

    /**
     * One order. The web client keeps the order form (size, mode, limit, stop, expiry, status) in the
     * last entry of {@code events} that the broker reported; while a request is under way the last
     * requested form counts. Answers without events carry the same fields on the order itself.
     */
    static BrokerOrder decodeOrder(JsonNode item, JsonNode parent) {
        String id = identifier(item.has("id") ? item.path("id") : item.path("orderId"));
        if (id == null) throw new IllegalStateException("Ungültige Order ohne Kennung.");
        JsonNode state = orderState(item);
        List<OrderExecution> executions = new ArrayList<OrderExecution>();
        for (JsonNode execution : item.path("executions")) {
            if (!execution.isObject()) continue;
            BigDecimal size = number(execution.has("size") ? execution.path("size") : execution.path("quantity"));
            BigDecimal price = number(execution.path("price"));
            if (size == null || price == null) continue;
            executions.add(new OrderExecution(size, price, time(execution.path("time")), booking(execution.path("booked"))));
        }
        OrderDraft.Side side = side(item.path("side"));
        String type = text(field(state, item, "mode"));
        if (side == null) side = side(item.path("type"));
        if (type == null && side(item.path("type")) == null) type = text(item.path("type"));
        JsonNode size = field(state, item, "size");
        return new BrokerOrder(id, identifier(inherited(item, parent, "instrumentId")), identifier(inherited(item, parent, "exchangeId")),
                side, type, number(size.isMissingNode() ? item.path("quantity") : size),
                number(field(state, item, "limit")), number(field(state, item, "stop")), validity(field(state, item, "expiry")),
                status(field(state, item, "status")), action(item.path("requestPending")),
                number(field(state, item, "totalExecutedSize")), executions,
                time(inherited(item, parent, "createdTime")), time(item.path("modifiedTime")));
    }

    /** The order form that counts: the broker's last report, or the last request while one is pending. */
    static JsonNode orderState(JsonNode item) {
        boolean pending = item.path("requestPending").asBoolean(false);
        JsonNode found = com.fasterxml.jackson.databind.node.MissingNode.getInstance();
        for (JsonNode event : item.path("events")) {
            String kind = event.path("type").asText("");
            boolean counts = pending ? kind.equals("request") || kind.equals("receipt") : kind.equals("report");
            if (counts && event.path("orderState").isObject()) found = event.path("orderState");
        }
        return found;
    }

    private static JsonNode field(JsonNode state, JsonNode item, String name) {
        return state.has(name) ? state.path(name) : item.path(name);
    }

    private static JsonNode inherited(JsonNode item, JsonNode parent, String name) {
        return item.has(name) || parent == null ? item.path(name) : parent.path(name);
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
                    : node.path("value").isTextual() ? node.path("value").textValue()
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
