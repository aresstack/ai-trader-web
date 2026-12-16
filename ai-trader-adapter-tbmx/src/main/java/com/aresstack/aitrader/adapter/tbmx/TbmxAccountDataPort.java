package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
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

    private JsonNode parse(String payload) {
        try {
            JsonNode result = json.readTree(payload);
            if (result == null) throw new IllegalStateException("Leere Bankantwort.");
            return result;
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Bankantwort konnte nicht gelesen werden.");
        }
    }

    private BigDecimal number(JsonNode node) { return node.isNumber() ? node.decimalValue() : null; }
    private String text(JsonNode node) { return node.isTextual() ? node.textValue() : null; }
}
