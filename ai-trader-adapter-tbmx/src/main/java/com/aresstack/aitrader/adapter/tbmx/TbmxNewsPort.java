package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

/**
 * One newsItems snapshot. The web protocol's period parameters are not verified, so this port
 * reports {@link com.aresstack.aitrader.domain.NewsHistoryMode#SNAPSHOT} and periods filter locally.
 *
 * <p>The provider's own web client narrows its list to the chosen security with a filter called {@code instrumentIds};
 * how that filter is written was never seen on the wire. So it is asked for in the obvious way, and the answer itself
 * tells whether that was understood: a list that also holds headlines on other securities was not narrowed.
 */
public final class TbmxNewsPort implements NewsPort {
    private static final System.Logger LOG = System.getLogger(TbmxNewsPort.class.getName());
    private final UnaryOperator<String> client;
    private final BooleanSupplier connected;
    private final ObjectMapper json = new ObjectMapper();
    /** False once an answer showed that the provider does not narrow the list this way. */
    private volatile boolean narrows = true;

    public TbmxNewsPort(TbmxSnapshotClient client) {
        this(question -> client.snapshot(question), () -> client.isConnected());
    }

    /** @param client answers a question with the provider's text */
    TbmxNewsPort(UnaryOperator<String> client, BooleanSupplier connected) {
        this.client = client;
        this.connected = connected;
    }

    @Override public List<NewsHeadline> loadNews() {
        return decode(client.apply("{\"type\":\"newsItems\",\"token\":\"-\"}"));
    }

    @Override public List<NewsHeadline> about(String instrumentId) {
        if (!narrows || instrumentId == null || instrumentId.isBlank()) return List.of();
        ObjectNode question = json.createObjectNode().put("type", "newsItems").put("token", "-");
        question.putArray("instrumentIds").add(instrumentId);
        List<NewsHeadline> answer;
        try {
            answer = decode(client.apply(question.toString()));
        } catch (RuntimeException refused) {
            if (connected.getAsBoolean()) {
                narrows = false;
                LOG.log(System.Logger.Level.INFO, "Meldungen zu einem einzelnen Wert: der Broker beantwortet die Frage nicht (" + refused.getMessage() + ")");
            }
            throw refused;
        }
        if (answer.stream().anyMatch(headline -> !headline.mentions(instrumentId))) {
            narrows = false;
            LOG.log(System.Logger.Level.INFO, "Meldungen zu einem einzelnen Wert: der Broker schickt trotzdem alle (" + answer.size() + ")");
            return List.of();
        }
        if (!answer.isEmpty()) {
            LOG.log(System.Logger.Level.INFO, "Meldungen zu einem einzelnen Wert: " + answer.size() + ", die älteste vom " + answer.getLast().time());
        }
        return answer;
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
