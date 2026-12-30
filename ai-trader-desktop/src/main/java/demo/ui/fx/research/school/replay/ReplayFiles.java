package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.application.replay.ReplayLog;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import com.aresstack.aitrader.domain.finder.ProductRules.Rule;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayRecord;
import com.aresstack.aitrader.domain.replay.ReplayResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** What the exercises keep between two starts: the results, and how the user likes to see the chart. */
final class ReplayFiles implements ReplayLog {
    private static final System.Logger LOG = System.getLogger(ReplayFiles.class.getName());

    /**
     * @param welcomed whether the user has seen the hint for new ones
     */
    record Look(List<IndicatorSpec> indicators, boolean welcomed) {
        Look {
            indicators = List.copyOf(indicators);
        }

        Look withIndicators(List<IndicatorSpec> chosen) {
            return new Look(chosen, welcomed);
        }

        Look welcomedNow() {
            return new Look(indicators, true);
        }
    }

    private final VersionedJsonFile results;
    private final VersionedJsonFile look;

    ReplayFiles(Path folder) {
        results = new VersionedJsonFile(folder.resolve("results.json"), 1, "1.0.0", null);
        look = new VersionedJsonFile(folder.resolve("view.json"), 1, "1.0.0", null);
    }

    // ---- results

    @Override public List<ReplayRecord> load() {
        List<ReplayRecord> records = new ArrayList<>();
        results.read().ifPresent(data -> data.path("cases").forEach(node -> {
            try {
                // An exercise this version does not know is left out, the others stay.
                ReplayExercise.of(node.path("exercise").asText()).ifPresent(exercise -> records.add(record(exercise, node)));
            } catch (RuntimeException damaged) {
                LOG.log(System.Logger.Level.WARNING, "Ein Übungsergebnis ist nicht lesbar", damaged);
            }
        }));
        return records;
    }

    @Override public void save(List<ReplayRecord> records) {
        ArrayNode cases = VersionedJsonFile.mapper().createArrayNode();
        for (ReplayRecord record : records) cases.add(node(record));
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.set("cases", cases);
        write(results, data);
    }

    private static ObjectNode node(ReplayRecord record) {
        ReplayResult result = record.result();
        ObjectNode node = VersionedJsonFile.mapper().createObjectNode();
        node.put("exercise", record.exercise().id()).put("round", record.round()).put("playedAt", record.playedAt().toString())
                .put("course", record.courseId()).put("name", record.name()).put("day", record.day().toString())
                .put("ending", result.ending().name());
        figure(node, "percent", result.percent());
        figure(node, "risk", result.risk());
        node.put("entryDay", result.entryDay());
        figure(node, "entry", result.entry());
        node.put("exitDay", result.exitDay());
        figure(node, "exit", result.exit());
        figure(node, "held", result.held());
        figure(node, "chance", result.chance());
        node.put("right", result.right());
        figure(node, "chanceRight", result.chanceRight());
        figure(node, "best", result.best());
        figure(node, "afterwards", result.afterwards());
        figure(node, "stopRange", result.stopRange());
        node.put("stopLowered", result.stopLowered());
        if (result.broken() != null) node.put("broken", result.broken().name());
        if (record.answer() != null) node.put("given", record.answer().given()).put("answer", record.answer().right()).put("answerLabel", record.answer().label());
        return node;
    }

    private static ReplayRecord record(ReplayExercise exercise, JsonNode node) {
        ReplayResult result = new ReplayResult(ReplayResult.Ending.valueOf(node.path("ending").asText()), figure(node, "percent"), figure(node, "risk"),
                node.path("entryDay").asInt(), figure(node, "entry"), node.path("exitDay").asInt(), figure(node, "exit"), figure(node, "held"),
                figure(node, "chance"), node.path("right").asBoolean(), figure(node, "chanceRight"), figure(node, "best"), figure(node, "afterwards"),
                figure(node, "stopRange"), node.path("stopLowered").asBoolean(), node.has("broken") ? Rule.valueOf(node.path("broken").asText()) : null);
        return new ReplayRecord(exercise, node.path("round").asInt(1), Instant.parse(node.path("playedAt").asText()), node.path("course").asText(),
                node.path("name").asText(), LocalDate.parse(node.path("day").asText()), result,
                // Which answer was given is kept since 2026-12-30.
                node.has("given") ? new ReplayRecord.Answer(node.path("given").asText(), node.path("answer").asText(), node.path("answerLabel").asText()) : null);
    }

    /** A figure that does not exist, e.g. the entry of a case without a purchase, is left out of the file. */
    private static void figure(ObjectNode node, String field, double value) {
        if (!Double.isNaN(value) && !Double.isInfinite(value)) node.put(field, Math.round(value * 1e6) / 1e6);
    }

    private static double figure(JsonNode node, String field) {
        return node.path(field).isNumber() ? node.path(field).asDouble() : Double.NaN;
    }

    // ---- the chart as the user likes it

    /** Empty until the user has practised once. */
    Optional<Look> look() {
        return look.read().map(ReplayFiles::look);
    }

    private static Look look(JsonNode data) {
        List<IndicatorSpec> indicators = new ArrayList<>();
        data.path("indicators").forEach(node -> {
            Map<String, String> parameters = new LinkedHashMap<>();
            node.path("parameters").properties().forEach(entry -> parameters.put(entry.getKey(), entry.getValue().asText()));
            IndicatorSpec.fromOverlay(new OverlaySpec(node.path("type").asText(), parameters)).ifPresent(indicators::add);
        });
        return new Look(indicators, data.path("welcomed").asBoolean());
    }

    void save(Look chosen) {
        ArrayNode indicators = VersionedJsonFile.mapper().createArrayNode();
        for (IndicatorSpec indicator : chosen.indicators()) {
            OverlaySpec overlay = indicator.toOverlay();
            ObjectNode node = indicators.addObject().put("type", overlay.type());
            overlay.parameters().forEach(node.putObject("parameters")::put);
        }
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.set("indicators", indicators);
        data.put("welcomed", chosen.welcomed());
        write(look, data);
    }

    /** What cannot be written costs the user nothing now, so it is only noted. */
    private static void write(VersionedJsonFile file, ObjectNode data) {
        try {
            file.write(data);
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, file.file() + " kann nicht gespeichert werden", failure);
        }
    }
}
