package com.aresstack.aitrader.adapter.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * One JSON document on disk with a schema number, shared by all local stores. Writing goes to a
 * temporary file that replaces the document atomically, after the previous content was copied to
 * a {@code .bak} file. Reading falls back to the backup when the document is damaged, and runs
 * the store's migration when the schema is older.
 *
 * <p>Layout: {@code {"schema": 2, "contract": "1.0.0", "data": …}}.
 */
public final class VersionedJsonFile {
    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule())
            .registerModule(new Jdk8Module()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(SerializationFeature.INDENT_OUTPUT);

    /** Turns the data of an older schema into the next one; called once per schema step. */
    @FunctionalInterface
    public interface Migration {
        JsonNode migrate(int fromSchema, JsonNode data);
    }

    private final Path file;
    private final int schema;
    private final String contract;
    private final Migration migration;

    /**
     * @param schema    current schema number of the document, starting at 1
     * @param contract  contract version written into the document
     * @param migration upgrades older data step by step; {@code null} when schema 1 is the only one
     */
    public VersionedJsonFile(Path file, int schema, String contract, Migration migration) {
        this.file = file;
        this.schema = schema;
        this.contract = contract;
        this.migration = migration;
    }

    /** The mapper every local store uses: java.time and Optional supported, ISO dates, indented. */
    public static ObjectMapper mapper() {
        return MAPPER;
    }

    public Path file() {
        return file;
    }

    /** The data migrated to the current schema; empty when neither document nor backup can be read. */
    public synchronized Optional<JsonNode> read() {
        Optional<JsonNode> data = read(file);
        return data.isPresent() ? data : read(backup());
    }

    private Optional<JsonNode> read(Path source) {
        if (!Files.isRegularFile(source)) return Optional.empty();
        try {
            JsonNode root = MAPPER.readTree(source.toFile());
            if (root == null || !root.has("data")) return Optional.empty();
            int found = root.path("schema").asInt(1);
            if (found > schema) return Optional.empty();
            JsonNode data = root.get("data");
            for (int step = found; step < schema; step++) {
                if (migration == null) return Optional.empty();
                data = migration.migrate(step, data);
            }
            return Optional.of(data);
        } catch (IOException | RuntimeException damaged) {
            return Optional.empty();
        }
    }

    /** True when the document was written by a newer version of the application. */
    public synchronized boolean newer() {
        if (!Files.isRegularFile(file)) return false;
        try {
            JsonNode root = MAPPER.readTree(file.toFile());
            return root != null && root.path("schema").asInt(1) > schema;
        } catch (IOException | RuntimeException damaged) {
            return false;
        }
    }

    /**
     * Replace the document; the previous content becomes the backup.
     *
     * @throws IllegalStateException when the existing document has a newer schema: an older
     *                               application must never overwrite data it cannot read
     */
    public synchronized void write(JsonNode data) {
        if (newer()) {
            throw new IllegalStateException(file.getFileName() + " stammt aus einer neueren Programmversion und wird nicht überschrieben.");
        }
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            ObjectNode root = MAPPER.createObjectNode();
            root.put("schema", schema);
            root.put("contract", contract);
            root.set("data", data);
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            MAPPER.writeValue(temporary.toFile(), root);
            // Keep the last readable state: a damaged document must never replace a good backup.
            if (read(file).isPresent()) Files.copy(file, backup(), StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not write " + file.getFileName() + ".", failure);
        }
    }

    /** Read, change and write in one step. */
    public synchronized void update(UnaryOperator<JsonNode> change) {
        write(change.apply(read().orElseGet(MAPPER::createObjectNode)));
    }

    private Path backup() {
        return file.resolveSibling(file.getFileName() + ".bak");
    }
}
