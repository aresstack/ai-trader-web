package demo.ui.fx.research.screener;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

/**
 * The user's Finviz export access in {@code screener/finviz-access.json}. Empty by default: the
 * screener then works with tables pasted from the browser. The token only leaves the machine in
 * requests to the export address.
 */
public final class FinvizAccessSettings {
    private final Path file;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private FinvizAccess access;

    public FinvizAccessSettings(Path file) {
        this.file = file;
    }

    public synchronized FinvizAccess get() {
        if (access == null) access = load();
        return access;
    }

    public synchronized void save(FinvizAccess value) {
        access = value;
        ObjectNode document = json.createObjectNode().put("exportAddress", value.exportAddress()).put("token", value.token());
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(document));
            try {
                Files.setPosixFilePermissions(temporary, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException windows) {
                // The user profile directory already restricts access there.
            }
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private FinvizAccess load() {
        if (!Files.exists(file)) return FinvizAccess.none();
        try {
            JsonNode node = json.readTree(Files.readString(file));
            return new FinvizAccess(node.path("exportAddress").asText(""), node.path("token").asText(""));
        } catch (IOException | RuntimeException unreadable) {
            return FinvizAccess.none();
        }
    }
}
