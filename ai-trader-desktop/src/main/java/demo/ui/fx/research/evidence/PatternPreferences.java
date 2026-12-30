package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.analysis.pattern.PatternTolerance;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * How strictly the user wants patterns to be recognised and in which order they are listed, kept in
 * {@code patterns.json}. Stored are the nearest degree of strictness and only the tolerances that differ from it, so
 * a value that a later version improves reaches everybody who has not set it himself. What holds is in
 * {@link PatternRules}, for every window alike.
 */
public final class PatternPreferences {
    private static final Logger LOG = Logger.getLogger(PatternPreferences.class.getName());
    private static final PatternPreferences INSTANCE = new PatternPreferences();

    private volatile Path file;
    private volatile boolean bestFirst;

    private PatternPreferences() {
    }

    public static PatternPreferences get() {
        return INSTANCE;
    }

    /** Keeps them in this file from now on and applies what it holds. */
    public synchronized void install(Path target) {
        file = target;
        JsonNode kept = read(target);
        bestFirst = kept.path("bestFirst").asBoolean(false);
        PatternRules.use(settings(kept));
    }

    /** What holds at the moment. */
    public PatternSettings current() {
        return PatternRules.inForce();
    }

    /** Applies the tolerances at once and keeps them. */
    public synchronized void save(PatternSettings settings) {
        if (settings.equals(current())) return;
        if (file != null) write(file, settings, bestFirst);
        PatternRules.use(settings);
    }

    /** Whether lists of patterns begin with the ones that were right more often than usual. */
    public boolean bestFirst() {
        return bestFirst;
    }

    public synchronized void bestFirst(boolean on) {
        if (on == bestFirst) return;
        bestFirst = on;
        if (file != null) write(file, current(), on);
    }

    private static JsonNode read(Path target) {
        if (target != null && Files.exists(target)) {
            try {
                return new ObjectMapper().readTree(Files.readString(target));
            } catch (IOException | RuntimeException failure) {
                LOG.log(Level.WARNING, "Die Toleranzen der Muster ließen sich nicht lesen, es gelten die normalen.", failure);
            }
        }
        return MissingNode.getInstance();
    }

    private static PatternSettings settings(JsonNode kept) {
        PatternSettings settings = PatternSettings.of(PatternStrictness.byId(kept.path("strictness").asText()));
        for (PatternTolerance tolerance : PatternTolerance.values()) {
            JsonNode value = kept.path("tolerances").path(tolerance.id());
            if (value.isNumber()) settings = settings.with(tolerance, value.asDouble());
        }
        return settings;
    }

    private static void write(Path target, PatternSettings settings, boolean bestFirst) {
        ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        ObjectNode node = json.createObjectNode();
        node.put("schemaVersion", 1);
        node.put("strictness", settings.nearest().id());
        ObjectNode tolerances = node.putObject("tolerances");
        settings.differences(settings.nearest()).forEach((tolerance, value) -> tolerances.put(tolerance.id(), value));
        node.put("bestFirst", bestFirst);
        try {
            Files.createDirectories(target.toAbsolutePath().getParent());
            Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(node));
            AtomicFiles.replace(temporary, target);
        } catch (IOException failure) {
            LOG.log(Level.WARNING, "Die Toleranzen der Muster gelten nur bis zum Beenden.", failure);
        }
    }
}
