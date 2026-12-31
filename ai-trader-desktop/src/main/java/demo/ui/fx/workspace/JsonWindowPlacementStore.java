package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.workspace.WindowPlacement;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** The main window's last place in a small JSON file; a missing or unreadable file means "none". */
public final class JsonWindowPlacementStore {
    private final Path file;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private WindowPlacement written;

    public JsonWindowPlacementStore(Path file) {
        this.file = file;
    }

    public synchronized Optional<WindowPlacement> load() {
        if (!Files.exists(file)) return Optional.empty();
        try {
            return read(json.readTree(Files.readString(file)));
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    static Optional<WindowPlacement> read(JsonNode node) {
        if (!node.path("width").isNumber() || !node.path("height").isNumber() || !node.path("x").isNumber() || !node.path("y").isNumber()) {
            return Optional.empty();
        }
        return Optional.of(new WindowPlacement(node.path("x").asDouble(), node.path("y").asDouble(),
                node.path("width").asDouble(), node.path("height").asDouble(), node.path("maximized").asBoolean(false)));
    }

    static void write(ObjectNode node, WindowPlacement placement) {
        node.put("x", placement.x()).put("y", placement.y()).put("width", placement.width())
                .put("height", placement.height()).put("maximized", placement.maximized());
    }

    /** Best effort: a place that cannot be written is simply not remembered. */
    public synchronized void save(WindowPlacement placement) {
        if (placement.equals(written)) return;
        ObjectNode root = json.createObjectNode();
        write(root, placement);
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(root));
            AtomicFiles.replace(temporary, file);
            written = placement;
        } catch (IOException | RuntimeException failure) {
            // Not worth interrupting the user for.
        }
    }
}
