package com.aresstack.aitrader.adapter.local.journal;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.journal.JournalBook;
import com.aresstack.aitrader.application.journal.JournalStore;
import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalNote;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Keeps the journal in one JSON file. These are the user's own trades: they stay in this file and are never written to a
 * log. A line that cannot be read is left out, the others stay.
 */
public final class JsonJournalStore implements JournalStore {
    private static final System.Logger LOG = System.getLogger(JsonJournalStore.class.getName());
    private static final ObjectMapper MAPPER = VersionedJsonFile.mapper().copy()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .setNodeFactory(JsonNodeFactory.withExactBigDecimals(true));

    private final VersionedJsonFile file;

    public JsonJournalStore(Path file) {
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public Content load() {
        JsonNode data = file.read().orElse(null);
        if (data == null) return Content.EMPTY;
        List<Kept> books = new ArrayList<>();
        for (JsonNode node : data.path("books")) {
            JournalBook book = value(node.path("book"), JournalBook.class).orElse(null);
            if (book == null) continue;
            List<JournalExecution> executions = new ArrayList<>();
            for (JsonNode line : node.path("executions")) value(line, JournalExecution.class).ifPresent(executions::add);
            books.add(new Kept(book, executions));
        }
        Map<String, JournalNote> notes = new LinkedHashMap<>();
        data.path("notes").properties().forEach(entry -> value(entry.getValue(), JournalNote.class).ifPresent(note -> notes.put(entry.getKey(), note)));
        return new Content(books, notes);
    }

    private static <T> Optional<T> value(JsonNode node, Class<T> type) {
        try {
            return Optional.ofNullable(MAPPER.treeToValue(node, type));
        } catch (JsonProcessingException | RuntimeException damaged) {
            // Its content is private, so only that it happened is told.
            LOG.log(System.Logger.Level.WARNING, "Eine Zeile des Handelstagebuchs ist nicht lesbar und fehlt: " + type.getSimpleName());
            return Optional.empty();
        }
    }

    @Override public void save(Content content) {
        ObjectNode data = MAPPER.createObjectNode();
        ArrayNode books = data.putArray("books");
        for (Kept kept : content.books()) books.addObject().<ObjectNode>set("book", MAPPER.valueToTree(kept.book())).set("executions", MAPPER.valueToTree(kept.executions()));
        ObjectNode notes = data.putObject("notes");
        content.notes().forEach((trade, note) -> notes.set(trade, MAPPER.valueToTree(note)));
        file.write(data);
    }
}
