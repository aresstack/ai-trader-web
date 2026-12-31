package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.ComparisonSpec;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** How a chart's settings are written, the same in the perspectives and in the chart templates. */
final class ChartSettingsJson {
    private ChartSettingsJson() {
    }

    /**
     * An open chart keeps its own range and period, so that a small one can show the month beside a big one of today; only a
     * new chart starts with today in one-minute candles. What this version does not know falls back to that.
     */
    static ChartSettings read(JsonNode node) {
        return new ChartSettings(value(ChartRange.class, node.path("range")), value(AggregationPeriod.class, node.path("period")),
                value(ChartStyle.class, node.path("style")), node.path("showVolume").asBoolean(true), overlays(node.path("indicators")),
                comparisons(node.path("comparisons")), node.path("analysis").asBoolean(false), node.path("contributions").asBoolean(false),
                node.has("patterns") ? strings(node.path("patterns")) : null, node.path("patternsHidden").asBoolean(false),
                node.has("patternFilter") ? node.path("patternFilter").asText() : null,
                node.path("patternLines").asInt(0), node.path("productPrices").asBoolean(true));
    }

    static List<OverlaySpec> overlays(JsonNode node) {
        List<OverlaySpec> overlays = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.path("type").isTextual()) continue;
            Map<String, String> parameters = new LinkedHashMap<>();
            item.path("parameters").fields().forEachRemaining(entry -> parameters.put(entry.getKey(), entry.getValue().asText()));
            overlays.add(new OverlaySpec(item.path("type").asText(), parameters, item.path("hidden").asBoolean(false),
                    item.path("colour").asText(""), item.path("sound").asText("")));
        }
        return overlays;
    }

    private static List<ComparisonSpec> comparisons(JsonNode node) {
        List<ComparisonSpec> comparisons = new ArrayList<>();
        for (JsonNode item : node) {
            if (item.path("subject").asText("").isBlank()) continue;
            comparisons.add(new ComparisonSpec(item.path("subject").asText(), item.path("label").asText(""),
                    item.path("colour").asText(""), item.path("hidden").asBoolean(false)));
        }
        return comparisons;
    }

    private static List<String> strings(JsonNode node) {
        List<String> strings = new ArrayList<>();
        for (JsonNode item : node) if (item.isTextual() && !strings.contains(item.asText())) strings.add(item.asText());
        return strings;
    }

    private static <E extends Enum<E>> E value(Class<E> type, JsonNode name) {
        try {
            return name.asText("").isBlank() ? null : Enum.valueOf(type, name.asText());
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    static void write(ObjectNode node, ChartSettings chart) {
        node.put("range", chart.range().name())
                .put("period", chart.period().name()).put("style", chart.style().name())
                .put("showVolume", chart.showVolume());
        if (chart.analysis()) node.put("analysis", true);
        if (chart.contributions()) node.put("contributions", true);
        // Without a word about it nobody has changed to the share.
        if (!chart.productPrices()) node.put("productPrices", false);
        if (chart.patternsHidden()) node.put("patternsHidden", true);
        if (chart.patternFilter() != null) node.put("patternFilter", chart.patternFilter());
        if (chart.patternLines() > 0) node.put("patternLines", chart.patternLines());
        if (chart.patterns() != null) {
            ArrayNode patterns = node.putArray("patterns");
            chart.patterns().forEach(patterns::add);
        }
        if (!chart.overlays().isEmpty()) {
            ArrayNode indicators = node.putArray("indicators");
            for (OverlaySpec overlay : chart.overlays()) {
                ObjectNode written = indicators.addObject().put("type", overlay.type());
                if (overlay.hidden()) written.put("hidden", true);
                if (!overlay.colour().isEmpty()) written.put("colour", overlay.colour());
                if (!overlay.sound().isEmpty()) written.put("sound", overlay.sound());
                ObjectNode parameters = written.putObject("parameters");
                overlay.parameters().forEach(parameters::put);
            }
        }
        if (!chart.comparisons().isEmpty()) {
            ArrayNode comparisons = node.putArray("comparisons");
            for (ComparisonSpec comparison : chart.comparisons()) {
                ObjectNode written = comparisons.addObject().put("subject", comparison.subject());
                if (!comparison.label().isEmpty()) written.put("label", comparison.label());
                if (!comparison.colour().isEmpty()) written.put("colour", comparison.colour());
                if (comparison.hidden()) written.put("hidden", true);
            }
        }
    }
}
