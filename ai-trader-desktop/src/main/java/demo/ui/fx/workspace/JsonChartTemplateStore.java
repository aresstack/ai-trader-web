package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.chart.template.ChartTemplate;
import com.aresstack.aitrader.application.chart.template.ChartTemplate.Part;
import com.aresstack.aitrader.application.chart.template.ChartTemplateSet;
import com.aresstack.aitrader.application.chart.template.ChartedKind;
import com.aresstack.aitrader.application.port.ChartTemplateStore;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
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
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Versioned JSON file with the chart templates. Before the first one is saved there are some to begin with, and what the
 * user kept as indicator profiles in earlier versions: templates that hold the indicators alone.
 */
public final class JsonChartTemplateStore implements ChartTemplateStore {
    public static final int SCHEMA_VERSION = 1;
    /** As the volume stands among the indicators of a profile. */
    private static final String VOLUME = "VOLUME";

    private final Path file;
    private final Path profiles;
    private final List<ChartTemplate> first;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /**
     * @param profiles the indicator profiles of earlier versions; read once and never written
     * @param first    the templates to begin with
     */
    public JsonChartTemplateStore(Path file, Path profiles, List<ChartTemplate> first) {
        this.file = file;
        this.profiles = profiles;
        this.first = List.copyOf(first);
    }

    @Override public synchronized ChartTemplateSet load() {
        try {
            if (!Files.exists(file)) return begin();
            JsonNode root = json.readTree(Files.readString(file));
            if (root.path("schemaVersion").asInt(0) > SCHEMA_VERSION) {
                throw new IllegalStateException("Die Chartvorlagen stammen aus einer neueren Version.");
            }
            List<ChartTemplate> templates = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            for (JsonNode node : root.path("templates")) {
                Set<Part> parts = parts(node.path("parts"));
                if (parts.isEmpty() || node.path("name").asText("").isBlank()) continue;
                templates.add(new ChartTemplate(id(node, ids), node.path("name").asText(), parts, ChartSettingsJson.read(node.path("settings"))));
            }
            Map<ChartedKind, String> defaults = new EnumMap<>(ChartedKind.class);
            for (ChartedKind kind : ChartedKind.values()) {
                if (root.path("defaults").has(kind.name())) defaults.put(kind, root.path("defaults").path(kind.name()).asText());
            }
            return new ChartTemplateSet(templates, defaults);
        } catch (IOException failure) {
            throw new IllegalStateException("Die Chartvorlagen konnten nicht geladen werden.", failure);
        }
    }

    private ChartTemplateSet begin() throws IOException {
        if (!Files.exists(profiles)) return new ChartTemplateSet(first, Map.of());
        JsonNode root = json.readTree(Files.readString(profiles));
        List<ChartTemplate> templates = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode node : root.path("profiles")) {
            if (node.path("name").asText("").isBlank()) continue;
            List<OverlaySpec> indicators = new ArrayList<>(ChartSettingsJson.overlays(node.path("indicators")));
            // Most profiles are older than the volume's place among the indicators and say nothing about it: it stays in the chart.
            indicators.removeIf(indicator -> indicator.type().equals(VOLUME));
            templates.add(new ChartTemplate(id(node, ids), node.path("name").asText(), Set.of(Part.INDICATORS),
                    ChartSettings.defaults().withOverlays(indicators)));
        }
        Map<ChartedKind, String> defaults = new EnumMap<>(ChartedKind.class);
        String chosen = root.path("defaultId").asText("");
        if (!chosen.isEmpty()) for (ChartedKind kind : ChartedKind.values()) defaults.put(kind, chosen);
        templates.addAll(first);
        return new ChartTemplateSet(templates, defaults);
    }

    /** Hand-written entries may lack an id or repeat one; they get one of their own. */
    private static String id(JsonNode node, Set<String> taken) {
        String id = node.path("id").asText("");
        if (id.isBlank() || !taken.add(id)) taken.add(id = UUID.randomUUID().toString());
        return id;
    }

    private static Set<Part> parts(JsonNode node) {
        Set<Part> parts = EnumSet.noneOf(Part.class);
        for (JsonNode name : node) for (Part part : Part.values()) if (part.name().equals(name.asText())) parts.add(part);
        return parts;
    }

    @Override public synchronized void save(ChartTemplateSet set) {
        ObjectNode root = json.createObjectNode();
        root.put("schemaVersion", SCHEMA_VERSION);
        ObjectNode defaults = root.putObject("defaults");
        for (ChartedKind kind : ChartedKind.values()) if (set.defaults().containsKey(kind)) defaults.put(kind.name(), set.defaults().get(kind));
        ArrayNode templates = root.putArray("templates");
        for (ChartTemplate template : set.templates()) {
            ObjectNode node = templates.addObject().put("id", template.id()).put("name", template.name());
            ArrayNode parts = node.putArray("parts");
            for (Part part : Part.values()) if (template.parts().contains(part)) parts.add(part.name());
            ChartSettingsJson.write(node.putObject("settings"), template.settings());
        }
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(root));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new IllegalStateException("Die Chartvorlagen konnten nicht gespeichert werden.", failure);
        }
    }
}
