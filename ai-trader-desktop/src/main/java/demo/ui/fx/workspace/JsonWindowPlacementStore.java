package demo.ui.fx.workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.window.WindowPlacement;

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
            JsonNode root = json.readTree(Files.readString(file));
            if (!root.path("width").isNumber() || !root.path("height").isNumber()
                    || !root.path("x").isNumber() || !root.path("y").isNumber()) {
                return Optional.empty();
            }
            return Optional.of(new WindowPlacement(root.path("x").asDouble(), root.path("y").asDouble(),
                    root.path("width").asDouble(), root.path("height").asDouble(), root.path("maximized").asBoolean(false)));
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    /** Best effort: a place that cannot be written is simply not remembered. */
    public synchronized void save(WindowPlacement placement) {
        if (placement.equals(written)) return;
        ObjectNode root = json.createObjectNode();
        root.put("x", placement.x()).put("y", placement.y()).put("width", placement.width())
                .put("height", placement.height()).put("maximized", placement.maximized());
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
