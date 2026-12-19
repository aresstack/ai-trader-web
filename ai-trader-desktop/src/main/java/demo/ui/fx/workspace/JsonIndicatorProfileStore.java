package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.port.IndicatorProfileStore;
import com.aresstack.aitrader.application.profiles.IndicatorProfile;
import com.aresstack.aitrader.application.profiles.IndicatorProfileSet;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Versioned JSON file with the indicator profiles. Indicators use the same shape as a chart's
 * {@code indicators} in the perspectives file; entries and parameters this version does not know
 * are kept verbatim so a later version finds them again.
 */
public final class JsonIndicatorProfileStore implements IndicatorProfileStore {
    public static final int SCHEMA_VERSION = 1;

    private final Path file;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public JsonIndicatorProfileStore(Path file) {
        this.file = file;
    }

    @Override public synchronized IndicatorProfileSet load() {
        if (!Files.exists(file)) return IndicatorProfileSet.empty();
        try {
            JsonNode root = json.readTree(Files.readString(file));
            if (root.path("schemaVersion").asInt(0) > SCHEMA_VERSION) {
                throw new IllegalStateException("Indikatorprofile stammen aus einer neueren Version.");
            }
            List<IndicatorProfile> profiles = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            for (JsonNode node : root.path("profiles")) {
                String name = node.path("name").asText("").strip();
                if (name.isEmpty()) continue;
                // Hand-written or pre-release entries may lack an id; give them a fresh, unique one.
                String id = node.path("id").asText("");
                if (id.isBlank() || !ids.add(id)) {
                    id = UUID.randomUUID().toString();
                    ids.add(id);
                }
                profiles.add(new IndicatorProfile(id, name, readIndicators(node.path("indicators"))));
            }
            return new IndicatorProfileSet(profiles, root.path("defaultId").asText(null));
        } catch (IOException failure) {
            throw new IllegalStateException("Indikatorprofile konnten nicht geladen werden.", failure);
        }
    }

    @Override public synchronized void save(IndicatorProfileSet set) {
        ObjectNode root = json.createObjectNode();
        root.put("schemaVersion", SCHEMA_VERSION);
        if (set.defaultId() != null) root.put("defaultId", set.defaultId());
        ArrayNode profiles = root.putArray("profiles");
        for (IndicatorProfile profile : set.profiles()) {
            ObjectNode node = profiles.addObject().put("id", profile.id()).put("name", profile.name());
            ArrayNode indicators = node.putArray("indicators");
            for (OverlaySpec overlay : profile.indicators()) {
                ObjectNode written = indicators.addObject().put("type", overlay.type());
                ObjectNode parameters = written.putObject("parameters");
                overlay.parameters().forEach(parameters::put);
            }
        }
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(root));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new IllegalStateException("Indikatorprofile konnten nicht gespeichert werden.", failure);
        }
    }

    private static List<OverlaySpec> readIndicators(JsonNode node) {
        List<OverlaySpec> indicators = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.path("type").isTextual()) continue;
            Map<String, String> parameters = new LinkedHashMap<>();
            item.path("parameters").fields().forEachRemaining(entry -> parameters.put(entry.getKey(), entry.getValue().asText()));
            indicators.add(new OverlaySpec(item.path("type").asText(), parameters));
        }
        return indicators;
    }
}
