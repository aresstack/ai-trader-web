package com.aresstack.aitrader.adapter.tbmx;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

public final class AccountSchemaProbe {
    private static final Set<String> FIELDS = new HashSet<String>(Arrays.asList(
            "id", "accountId", "instrumentId", "currencyId", "currency", "exchangeId",
            "netSize", "netValue", "unrealisedAverageCost", "referencePrice", "amount",
            "positions", "entries", "items", "orders", "executions", "status", "type",
            "side", "price", "size", "quantity", "totalExecutedSize", "requestPending",
            "booked", "value", "partial", "cash", "orderId", "limit", "stop", "time",
            "instrument", "exchange", "name", "lastValue", "available", "availableCash",
            "availableAmount", "currencyConversion", "totalCashInSystemCurrency",
            "account", "accounts", "balance", "cashBalance", "buyingPower", "portfolio",
            "count", "result", "data", "mode", "expiry", "createdTime", "modifiedTime"));

    private final TbmxSnapshotClient client;
    private final ObjectMapper json = new ObjectMapper();

    public AccountSchemaProbe(TbmxSnapshotClient client) {
        this.client = client;
    }

    public String inspect() {
        StringBuilder output = new StringBuilder();
        try {
            JsonNode accounts = json.readTree(client.snapshot(topic("accountIds", null)));
            output.append("accountIds: ").append(shape(accounts, 0)).append('\n');
            String accountId = firstAccountId(accounts);
            if (accountId == null) {
                output.append("Weitere Abfragen: keine verwendbare Konto-ID geliefert.\n");
                return output.toString();
            }
            for (String service : Arrays.asList("portfolio", "cash", "orders")) {
                try {
                    JsonNode result = json.readTree(client.snapshot(topic(service, accountId)));
                    output.append(service).append(": ").append(shape(result, 0)).append('\n');
                } catch (RuntimeException failure) {
                    output.append(service).append(": ").append(classify(failure)).append('\n');
                }
            }
        } catch (RuntimeException failure) {
            output.append("accountIds: ").append(classify(failure)).append('\n');
        } catch (java.io.IOException failure) {
            output.append("Antwort: ungueltiges JSON\n");
        }
        return output.toString();
    }

    private String topic(String type, String accountId) {
        com.fasterxml.jackson.databind.node.ObjectNode request = json.createObjectNode()
                .put("type", type).put("token", "-");
        if (accountId != null) request.put("accountId", accountId);
        return request.toString();
    }

    private String firstAccountId(JsonNode accounts) {
        if (accounts == null || !accounts.isArray()) return null;
        for (JsonNode account : accounts) if (account.isTextual()) return account.textValue();
        return null;
    }

    private String classify(RuntimeException failure) {
        String message = failure.getMessage();
        if (message != null && message.contains("Zeitüberschreitung")) return "Zeitueberschreitung";
        if (message != null && message.contains("abgelehnt")) return "vom Server abgelehnt";
        if (message != null && message.contains("Verbindung")) return "Verbindung nicht verfuegbar";
        return "Abruf fehlgeschlagen";
    }

    String shape(JsonNode value, int depth) {
        if (value == null || value.isNull()) return "null";
        if (depth >= 5) return "nested";
        if (value.isObject()) {
            List<String> fields = new ArrayList<String>();
            boolean other = false;
            Iterator<String> names = value.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (FIELDS.contains(name)) fields.add(name + ":" + shape(value.get(name), depth + 1));
                else other = true;
            }
            Collections.sort(fields);
            if (other) fields.add("<other-fields>");
            return "{" + String.join(",", fields) + "}";
        }
        if (value.isArray()) {
            Set<String> variants = new java.util.TreeSet<String>();
            for (JsonNode element : value) {
                variants.add(shape(element, depth + 1));
                if (variants.size() >= 20) break;
            }
            return "[" + String.join("|", variants) + "]";
        }
        if (value.isTextual()) return "string";
        if (value.isNumber()) return "number";
        if (value.isBoolean()) return "boolean";
        return "other";
    }
}
