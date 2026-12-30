package com.aresstack.aitrader.adapter.local.watchlist;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.watchlist.FiguresBook;
import com.aresstack.aitrader.application.watchlist.WatchFigures;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Keeps the daily figures of the watched values in one JSON file, so a list is filled right after the start. It holds nothing
 * that cannot be read again: an entry this version cannot read is left out.
 */
public final class JsonFiguresStore implements FiguresBook.Store {
    private final ObjectMapper mapper = VersionedJsonFile.mapper().copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final VersionedJsonFile file;

    public JsonFiguresStore(Path file) {
        // Prices as text: a number in JSON would come back as 90.0 for 90.
        mapper.configOverride(BigDecimal.class).setFormat(JsonFormat.Value.forShape(JsonFormat.Shape.STRING));
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public Map<String, WatchFigures> load() {
        Map<String, WatchFigures> figures = new LinkedHashMap<>();
        JsonNode root = file.read().orElseGet(mapper::createObjectNode);
        for (Map.Entry<String, JsonNode> entry : root.properties()) {
            try {
                figures.put(entry.getKey(), mapper.treeToValue(entry.getValue(), WatchFigures.class));
            } catch (JsonProcessingException unreadable) {
                System.getLogger(JsonFiguresStore.class.getName()).log(System.Logger.Level.DEBUG, "Tageswerte nicht gelesen: {0}",
                        unreadable.getOriginalMessage());
            }
        }
        return figures;
    }

    @Override public void save(Map<String, WatchFigures> figures) {
        ObjectNode root = mapper.createObjectNode();
        figures.forEach((listing, value) -> root.set(listing, mapper.valueToTree(value)));
        file.write(root);
    }
}
