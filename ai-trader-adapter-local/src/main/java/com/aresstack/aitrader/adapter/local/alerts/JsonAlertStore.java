package com.aresstack.aitrader.adapter.local.alerts;

import com.aresstack.aitrader.adapter.local.SecurityJson;
import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.alerts.AlertStore;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps the alarms in one JSON file. An alarm that cannot be read is left out, the others stay. A file written by a
 * newer version of the program is neither read nor overwritten.
 */
public final class JsonAlertStore implements AlertStore {
    private static final System.Logger LOG = System.getLogger(JsonAlertStore.class.getName());

    private final VersionedJsonFile file;

    public JsonAlertStore(Path file) {
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public List<Stored> load() {
        List<Stored> alerts = new ArrayList<>();
        for (JsonNode node : file.read().map(data -> data.path("alerts")).orElseGet(() -> VersionedJsonFile.mapper().createArrayNode())) {
            try {
                alerts.add(alert(node));
            } catch (RuntimeException damaged) {
                LOG.log(System.Logger.Level.WARNING, "Ein gespeicherter Alarm ist nicht lesbar und fehlt", damaged);
            }
        }
        return alerts;
    }

    @Override public void save(List<Stored> alerts) {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        ArrayNode nodes = data.putArray("alerts");
        for (Stored alert : alerts) nodes.add(node(alert));
        file.write(data);
    }

    private static ObjectNode node(Stored alert) {
        ObjectNode node = VersionedJsonFile.mapper().createObjectNode();
        node.put("id", alert.id()).put("kind", alert.kind());
        texts(node.putObject("settings"), alert.settings());
        if (alert.instrument() != null) node.set("instrument", SecurityJson.write(alert.instrument()));
        if (alert.listing() != null) node.set("listing", SecurityJson.write(alert.listing()));
        text(node, "note", alert.note());
        text(node, "by", alert.by());
        text(node, "key", alert.key());
        node.put("repeating", alert.repeating());
        time(node, "until", alert.until());
        node.put("on", alert.on());
        node.put("proposed", alert.proposed());
        time(node, "created", alert.created());
        if (alert.createdPrice() != null) node.put("createdPrice", alert.createdPrice().toPlainString());
        texts(node.putObject("memory"), alert.memory());
        time(node, "watchedUntil", alert.watchedUntil());
        if (alert.last() != null) node.set("last", hit(alert.last()));
        return node;
    }

    private static Stored alert(JsonNode node) {
        return new Stored(node.path("id").asText(), SecurityJson.instrument(node.get("instrument")), SecurityJson.listing(node.get("listing")),
                node.path("kind").asText(), texts(node.path("settings")), node.path("note").asText(""), node.path("by").asText(""),
                node.path("key").asText(""), node.path("repeating").asBoolean(), time(node.path("until")), node.path("on").asBoolean(true),
                node.path("proposed").asBoolean(), time(node.path("created")), SecurityJson.number(node.path("createdPrice"), null),
                texts(node.path("memory")), time(node.path("watchedUntil")), hit(node.path("last")));
    }

    private static ObjectNode hit(AlertHit hit) {
        ObjectNode node = VersionedJsonFile.mapper().createObjectNode();
        time(node, "time", hit.time());
        if (hit.price() != null) node.put("price", hit.price().toPlainString());
        text(node, "headline", hit.headline());
        text(node, "sentence", hit.sentence());
        text(node, "detail", hit.detail());
        node.put("missed", hit.missed());
        node.put("seen", hit.seen());
        return node;
    }

    private static AlertHit hit(JsonNode node) {
        Instant time = time(node.path("time"));
        return time == null ? null : new AlertHit(time, SecurityJson.number(node.path("price"), null), node.path("headline").asText(""),
                node.path("sentence").asText(""), node.path("detail").asText(""), node.path("missed").asBoolean(), node.path("seen").asBoolean());
    }

    private static void texts(ObjectNode node, Map<String, String> values) {
        values.forEach(node::put);
    }

    private static Map<String, String> texts(JsonNode node) {
        Map<String, String> values = new LinkedHashMap<>();
        node.properties().forEach(field -> values.put(field.getKey(), field.getValue().asText()));
        return values;
    }

    private static void text(ObjectNode node, String name, String value) {
        if (value != null && !value.isEmpty()) node.put(name, value);
    }

    private static void time(ObjectNode node, String name, Instant value) {
        if (value != null) node.put(name, value.toString());
    }

    private static Instant time(JsonNode node) {
        if (!node.isTextual()) return null;
        try {
            return Instant.parse(node.asText());
        } catch (DateTimeException damaged) {
            return null;
        }
    }
}
