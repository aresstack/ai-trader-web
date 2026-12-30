package com.aresstack.aitrader.adapter.local.quotes;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.exchanges.SpreadMemory;
import com.aresstack.aitrader.application.exchanges.SpreadMemory.Day;
import com.aresstack.aitrader.application.exchanges.SpreadMemory.Kept;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Keeps how far bid and ask usually lie apart, by listing and day, in one JSON file. A damaged entry is left out. */
public final class JsonSpreadMemory implements SpreadMemory.Store {
    private final VersionedJsonFile file;

    public JsonSpreadMemory(Path file) {
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public List<Kept> load() {
        List<Kept> kept = new ArrayList<>();
        file.read().ifPresent(data -> data.path("listings").properties().forEach(entry ->
                kept.add(new Kept(entry.getKey(), days(entry.getValue().path("open")), days(entry.getValue().path("closed"))))));
        return kept;
    }

    @Override public void save(List<Kept> kept) {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        ObjectNode listings = data.putObject("listings");
        for (Kept entry : kept) {
            ObjectNode listing = listings.putObject(entry.listing());
            write(listing.putArray("open"), entry.open());
            write(listing.putArray("closed"), entry.closed());
        }
        file.write(data);
    }

    private static void write(ArrayNode target, List<Day> days) {
        for (Day day : days) target.addObject().put("day", day.day().toString()).put("sum", day.sum()).put("count", day.count());
    }

    private static List<Day> days(JsonNode nodes) {
        List<Day> days = new ArrayList<>();
        for (JsonNode node : nodes) {
            try {
                if (node.path("count").asInt() > 0) days.add(new Day(LocalDate.parse(node.path("day").asText()), node.path("sum").asDouble(), node.path("count").asInt()));
            } catch (DateTimeException damaged) {
                // The other days still count.
            }
        }
        return days;
    }
}
