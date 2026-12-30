package demo.ui.fx.world;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.world.CaseArchive;
import com.aresstack.aitrader.domain.world.CaseReport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Keeps the reports of the running events in one file, so a trade dispute of three months does not begin last week. */
final class CaseFile implements CaseArchive {
    private final VersionedJsonFile file;

    CaseFile(Path file) {
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public List<CaseReport> load() {
        List<CaseReport> reports = new ArrayList<>();
        file.read().ifPresent(data -> data.path("reports").forEach(entry -> {
            String id = entry.path("id").asText("");
            Instant time = time(entry.path("time").asText(""));
            // A line somebody damaged is one report less, not a lost history.
            if (id.isEmpty() || time == null) return;
            reports.add(new CaseReport(id, time, entry.path("headline").asText(""), entry.path("source").asText(""), entry.path("url").asText(""),
                    entry.path("by").asText(""), List.copyOf(words(entry.path("tags"))), words(entry.path("countries"))));
        }));
        return reports;
    }

    @Override public void save(List<CaseReport> reports) {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        ArrayNode all = data.putArray("reports");
        for (CaseReport report : reports) {
            ObjectNode entry = all.addObject();
            entry.put("id", report.id());
            entry.put("time", report.time().toString());
            entry.put("headline", report.headline());
            put(entry, "source", report.source());
            put(entry, "url", report.url());
            put(entry, "by", report.carriedBy());
            if (!report.tags().isEmpty()) report.tags().forEach(entry.putArray("tags")::add);
            if (!report.countries().isEmpty()) report.countries().stream().sorted().forEach(entry.putArray("countries")::add);
        }
        file.write(data);
    }

    private static void put(ObjectNode entry, String name, String text) {
        if (!text.isEmpty()) entry.put(name, text);
    }

    private static Set<String> words(JsonNode list) {
        Set<String> words = new LinkedHashSet<>();
        list.forEach(word -> words.add(word.asText()));
        return words;
    }

    private static Instant time(String text) {
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException damaged) {
            return null;
        }
    }
}
