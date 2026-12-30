package com.aresstack.aitrader.adapter.local.journal;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.depot.DepotCourse;
import com.aresstack.aitrader.application.depot.DepotCourseStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Keeps the value of the depots from day to day in one JSON file on this computer. Its content is never written to a log. */
public final class JsonDepotCourse implements DepotCourseStore {
    private final VersionedJsonFile file;
    private Map<String, List<DepotCourse.Day>> kept;
    private String index = "";

    public JsonDepotCourse(Path file) {
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    private Map<String, List<DepotCourse.Day>> kept() {
        if (kept != null) return kept;
        kept = new LinkedHashMap<>();
        JsonNode data = file.read().orElse(null);
        if (data == null) return kept;
        index = data.path("index").asText("");
        data.path("depots").properties().forEach(depot -> {
            List<DepotCourse.Day> days = new ArrayList<>();
            for (JsonNode day : depot.getValue()) {
                try {
                    days.add(new DepotCourse.Day(LocalDate.parse(day.path("day").asText()), day.path("value").asDouble(),
                            day.path("gained").isNumber() ? day.path("gained").asDouble() : null, day.path("held").asText("")));
                } catch (RuntimeException damaged) {
                    // One day less in the picture.
                }
            }
            kept.put(depot.getKey(), List.copyOf(days));
        });
        return kept;
    }

    @Override public synchronized List<DepotCourse.Day> days(String account) {
        return kept().getOrDefault(account, List.of());
    }

    @Override public synchronized void save(String account, List<DepotCourse.Day> days) {
        kept().put(account, List.copyOf(days));
        write();
    }

    @Override public synchronized String index() {
        kept();
        return index;
    }

    @Override public synchronized void index(String isin) {
        kept();
        index = isin;
        write();
    }

    private void write() {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        data.put("index", index);
        ObjectNode depots = data.putObject("depots");
        kept.forEach((account, days) -> {
            var lines = depots.putArray(account);
            for (DepotCourse.Day day : days) {
                ObjectNode line = lines.addObject().put("day", day.day().toString()).put("value", day.value()).put("held", day.held());
                if (day.gained() != null) line.put("gained", day.gained());
            }
        });
        file.write(data);
    }
}
