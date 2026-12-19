package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.port.ShortcutStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** JSON file with the key bindings that differ from the defaults; an empty text means unbound. */
public final class JsonShortcutStore implements ShortcutStore {
    private final Path file;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public JsonShortcutStore(Path file) {
        this.file = file;
    }

    @Override public synchronized Map<String, String> load() {
        if (!Files.exists(file)) return Map.of();
        try {
            JsonNode root = json.readTree(Files.readString(file));
            Map<String, String> result = new LinkedHashMap<>();
            root.path("bindings").fields().forEachRemaining(entry -> result.put(entry.getKey(), entry.getValue().asText("")));
            return result;
        } catch (IOException failure) {
            throw new IllegalStateException("Tastenkombinationen konnten nicht geladen werden.", failure);
        }
    }

    @Override public synchronized void save(Map<String, String> overrides) {
        ObjectNode root = json.createObjectNode();
        root.put("schemaVersion", 1);
        ObjectNode bindings = root.putObject("bindings");
        overrides.forEach(bindings::put);
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(root));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new IllegalStateException("Tastenkombinationen konnten nicht gespeichert werden.", failure);
        }
    }
}
