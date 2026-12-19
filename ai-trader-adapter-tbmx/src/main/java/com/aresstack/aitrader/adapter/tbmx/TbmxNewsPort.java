package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * One newsItems snapshot. The web protocol's period parameters are not verified, so this port
 * reports {@link com.aresstack.aitrader.domain.NewsHistoryMode#SNAPSHOT} and periods filter locally.
 */
public final class TbmxNewsPort implements NewsPort {
    private final TbmxSnapshotClient client;
    private final ObjectMapper json = new ObjectMapper();

    public TbmxNewsPort(TbmxSnapshotClient client) {
        this.client = client;
    }

    @Override public List<NewsHeadline> loadNews() {
        return decode(client.snapshot("{\"type\":\"newsItems\",\"token\":\"-\"}"));
    }

    List<NewsHeadline> decode(String payload) {
        try {
            JsonNode root = json.readTree(payload);
            if (root == null || !root.isArray()) throw new IllegalStateException("Keine Nachrichtenliste empfangen.");
            List<NewsHeadline> result = new ArrayList<>();
            for (JsonNode node : root) {
                if (!node.path("id").isTextual() || !node.path("headline").isTextual()) continue;
                JsonNode time = node.path("modifiedTime");
                if (!time.isIntegralNumber()) time = node.path("createdTime");
                if (!time.isIntegralNumber()) continue;
                List<String> instrumentIds = new ArrayList<>();
                for (JsonNode id : node.path("instrumentIds")) if (id.isTextual()) instrumentIds.add(id.asText());
                // Element format of countryIds is not documented; keep textual or numeric ids verbatim.
                List<String> countryIds = new ArrayList<>();
                for (JsonNode id : node.path("countryIds")) {
                    if ((id.isTextual() || id.isNumber()) && !id.asText().isBlank()) countryIds.add(id.asText());
                }
                result.add(new NewsHeadline(node.path("id").asText(),
                        Instant.ofEpochMilli(time.longValue()), node.path("headline").asText(),
                        node.path("sourceId").asText(""), instrumentIds, countryIds));
            }
            if (!root.isEmpty() && result.isEmpty()) throw new IllegalStateException("Unbekanntes Nachrichtenformat.");
            return result.stream().sorted(Comparator.comparing(NewsHeadline::time).reversed()).toList();
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("Nachrichtenformat konnte nicht gelesen werden.");
        }
    }
}
