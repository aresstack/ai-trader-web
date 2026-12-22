package com.aresstack.aitrader.adapter.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionedJsonFileTest {
    @TempDir Path directory;

    private static ObjectNode data(String value) {
        return VersionedJsonFile.mapper().createObjectNode().put("value", value);
    }

    @Test void writesReadsAndKeepsABackup() throws Exception {
        VersionedJsonFile file = new VersionedJsonFile(directory.resolve("plans.json"), 1, "1.0.0", null);
        assertTrue(file.read().isEmpty());
        file.write(data("first"));
        file.write(data("second"));
        assertEquals("second", file.read().orElseThrow().path("value").asText());
        assertTrue(Files.readString(directory.resolve("plans.json.bak")).contains("first"));
    }

    @Test void fallsBackToTheBackupWhenTheDocumentIsDamaged() throws Exception {
        VersionedJsonFile file = new VersionedJsonFile(directory.resolve("plans.json"), 1, "1.0.0", null);
        file.write(data("first"));
        file.write(data("second"));
        Files.writeString(directory.resolve("plans.json"), "{ broken");
        assertEquals("first", file.read().orElseThrow().path("value").asText());
        // A damaged document must not overwrite the good backup on the next write.
        file.write(data("third"));
        assertTrue(Files.readString(directory.resolve("plans.json.bak")).contains("first"));
        assertEquals("third", file.read().orElseThrow().path("value").asText());
    }

    @Test void migratesOlderSchemasStepByStep() {
        Path path = directory.resolve("runs.json");
        new VersionedJsonFile(path, 1, "1.0.0", null).write(data("old"));
        VersionedJsonFile current = new VersionedJsonFile(path, 3, "1.0.0", (from, node) -> {
            ObjectNode next = ((ObjectNode) node).deepCopy();
            next.put("value", node.path("value").asText() + ">" + (from + 1));
            return next;
        });
        JsonNode migrated = current.read().orElseThrow();
        assertEquals("old>2>3", migrated.path("value").asText());
    }

    @Test void refusesADocumentFromANewerVersion() {
        Path path = directory.resolve("runs.json");
        new VersionedJsonFile(path, 2, "1.0.0", null).write(data("future"));
        assertTrue(new VersionedJsonFile(path, 1, "1.0.0", null).read().isEmpty());
    }

    @Test void neverOverwritesADocumentFromANewerVersion() {
        Path path = directory.resolve("plans.json");
        new VersionedJsonFile(path, 2, "1.0.0", null).write(data("future"));
        VersionedJsonFile old = new VersionedJsonFile(path, 1, "1.0.0", null);
        assertTrue(old.newer());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> old.update(node -> data("old")));
        assertEquals("future", new VersionedJsonFile(path, 2, "1.0.0", null).read().orElseThrow().path("value").asText());
    }
}
