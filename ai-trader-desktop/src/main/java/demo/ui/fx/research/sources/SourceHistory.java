package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.sources.DataSources;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** When each provider last delivered, in a small file, so that "zuletzt geliefert" survives a restart. */
public final class SourceHistory implements DataSources.History {
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final Path file;

    public SourceHistory(Path file) {
        this.file = file;
    }

    @Override public Map<String, Instant> load() {
        Map<String, Instant> result = new LinkedHashMap<>();
        if (!Files.isRegularFile(file)) return result;
        JsonNode delivered;
        try {
            delivered = json.readTree(file.toFile()).path("delivered");
        } catch (IOException | RuntimeException damaged) {
            // The next delivery writes a fresh file.
            return result;
        }
        delivered.fields().forEachRemaining(entry -> {
            try {
                result.put(entry.getKey(), Instant.parse(entry.getValue().asText()));
            } catch (DateTimeException unreadable) {
                // One damaged line does not take the others with it.
            }
        });
        return result;
    }

    @Override public synchronized void save(Map<String, Instant> delivered) {
        try {
            ObjectNode root = json.createObjectNode();
            root.put("schema", 1);
            ObjectNode times = root.putObject("delivered");
            delivered.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> times.put(entry.getKey(), entry.getValue().toString()));
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            json.writeValue(temporary.toFile(), root);
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
