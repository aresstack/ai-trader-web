package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.defaults.ChartRule;
import com.aresstack.aitrader.application.defaults.ListingRule;
import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import com.aresstack.aitrader.application.port.SelectionPolicyStore;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** JSON file with venue rules, chart defaults and remembered manual choices. */
public final class JsonSelectionPolicyStore implements SelectionPolicyStore {
    private static final List<String> FORMER_CHART_EXCHANGES = List.of("XTR", "TDG");
    private final Path file;
    private final String formerPreferredExchange;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public JsonSelectionPolicyStore(Path file) {
        this(file, "");
    }

    /** @param formerPreferredExchange the preferred venue set before this file kept it; blank when there was none */
    public JsonSelectionPolicyStore(Path file, String formerPreferredExchange) {
        this.file = file;
        this.formerPreferredExchange = formerPreferredExchange;
    }

    @Override public synchronized Optional<SelectionPolicy> load() {
        if (!Files.exists(file)) return Optional.empty();
        try {
            JsonNode root = json.readTree(Files.readString(file));
            List<ListingRule> rules = new ArrayList<>();
            for (JsonNode node : root.path("rules")) {
                String exchange = node.path("exchangeId").asText("");
                if (exchange.isBlank()) continue;
                rules.add(new ListingRule(node.path("instrumentType").asText(""), node.path("issuer").asText(""),
                        exchange, enumValue(ListingRule.Purpose.class, node.path("purpose").asText("ANY"))));
            }
            Map<String, String> perspectives = new LinkedHashMap<>();
            root.path("perspectiveExchange").fields().forEachRemaining(entry -> perspectives.put(entry.getKey(), entry.getValue().asText()));
            Map<String, String> remembered = new LinkedHashMap<>();
            root.path("remembered").fields().forEachRemaining(entry -> remembered.put(entry.getKey(), entry.getValue().asText()));
            List<ChartRule> chartRules = new ArrayList<>();
            for (JsonNode node : root.path("chartRules")) chartRules.add(chartRule(node));
            ChartRule global = root.has("globalChart") ? chartRule(root.path("globalChart")) : null;
            List<String> chartExchanges = new ArrayList<>();
            for (JsonNode node : root.path("chartExchanges")) if (!node.asText("").isBlank()) chartExchanges.add(node.asText());
            // Stood there without anybody having asked for it, until the program compared the venues itself.
            if (chartExchanges.equals(FORMER_CHART_EXCHANGES)) chartExchanges.clear();
            return Optional.of(new SelectionPolicy(rules, root.path("globalExchange").asText(""), perspectives,
                    root.path("rememberManualChoice").asBoolean(true), remembered, chartRules, global,
                    root.path("preselectChartVenue").asBoolean(true),
                    chartExchanges.isEmpty() ? SelectionPolicy.DEFAULT_CHART_EXCHANGES : chartExchanges,
                    root.path("preferredExchange").asText(formerPreferredExchange)));
        } catch (IOException failure) {
            throw new IllegalStateException("Standardregeln konnten nicht geladen werden.", failure);
        }
    }

    @Override public synchronized void save(SelectionPolicy policy) {
        ObjectNode root = json.createObjectNode();
        root.put("schemaVersion", 1).put("preferredExchange", policy.preferredExchange())
                .put("globalExchange", policy.globalExchange())
                .put("rememberManualChoice", policy.rememberManualChoice())
                .put("preselectChartVenue", policy.preselectChartVenue());
        ArrayNode chartExchanges = root.putArray("chartExchanges");
        policy.chartExchanges().forEach(chartExchanges::add);
        ArrayNode rules = root.putArray("rules");
        for (ListingRule rule : policy.rules()) {
            rules.addObject().put("instrumentType", rule.instrumentType()).put("issuer", rule.issuer())
                    .put("exchangeId", rule.exchangeId()).put("purpose", rule.purpose().name());
        }
        ObjectNode perspectives = root.putObject("perspectiveExchange");
        policy.perspectiveExchange().forEach(perspectives::put);
        ObjectNode remembered = root.putObject("remembered");
        policy.remembered().forEach(remembered::put);
        ArrayNode chartRules = root.putArray("chartRules");
        for (ChartRule rule : policy.chartRules()) writeChartRule(chartRules.addObject(), rule);
        writeChartRule(root.putObject("globalChart"), policy.globalChart());
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(root));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new IllegalStateException("Standardregeln konnten nicht gespeichert werden.", failure);
        }
    }

    private static ChartRule chartRule(JsonNode node) {
        return new ChartRule(node.path("instrumentType").asText(""),
                enumValue(ChartRange.class, node.path("range").asText("")),
                enumValue(AggregationPeriod.class, node.path("period").asText("")),
                enumValue(ChartStyle.class, node.path("style").asText("")));
    }

    private static void writeChartRule(ObjectNode node, ChartRule rule) {
        node.put("instrumentType", rule.instrumentType()).put("range", rule.range().name())
                .put("period", rule.period().name()).put("style", rule.style().name());
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String name) {
        try {
            return name.isBlank() ? null : Enum.valueOf(type, name);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
