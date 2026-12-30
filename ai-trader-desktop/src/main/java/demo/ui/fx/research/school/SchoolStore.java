package demo.ui.fx.research.school;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.school.SchoolMemory;
import com.aresstack.aitrader.application.school.SchoolProgress;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Keeps what the school remembers in its folder: {@code progress.json} for the way through the lessons and
 * {@code window.json} for how the user left the window, such as the entry looked up last and the figures typed into a
 * calculator.
 */
final class SchoolStore implements SchoolMemory {
    private static final System.Logger LOG = System.getLogger(SchoolStore.class.getName());
    private static final String CONTRACT = "1.0.0";

    private final VersionedJsonFile progress;
    private final VersionedJsonFile window;
    private Map<String, String> notes;

    SchoolStore(Path folder) {
        progress = new VersionedJsonFile(folder.resolve("progress.json"), 1, CONTRACT, null);
        window = new VersionedJsonFile(folder.resolve("window.json"), 1, CONTRACT, null);
    }

    @Override public SchoolProgress read() {
        return progress.read().map(SchoolStore::progress).orElse(SchoolProgress.NONE);
    }

    @Override public void write(SchoolProgress now) {
        try {
            progress.write(json(now));
        } catch (RuntimeException unwritable) {
            // A lesson goes on without its tick; the next change tries again.
            LOG.log(System.Logger.Level.WARNING, "Der Stand der Trading-Schule wurde nicht gespeichert", unwritable);
        }
    }

    // ── How the window was left ────────────────────────────────

    synchronized String noted(String name, String otherwise) {
        return notes().getOrDefault(name, otherwise);
    }

    synchronized void note(String name, String value) {
        if (value == null ? notes().remove(name) == null : value.equals(notes().put(name, value))) return;
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        new TreeMap<>(notes()).forEach(data::put);
        try {
            window.write(data);
        } catch (RuntimeException unwritable) {
            LOG.log(System.Logger.Level.DEBUG, "Das Fenster der Trading-Schule wurde nicht gespeichert", unwritable);
        }
    }

    private Map<String, String> notes() {
        if (notes == null) {
            notes = new HashMap<>();
            window.read().ifPresent(data -> data.fields().forEachRemaining(field -> notes.put(field.getKey(), field.getValue().asText())));
        }
        return notes;
    }

    // ── The document ───────────────────────────────────────────

    private static ObjectNode json(SchoolProgress now) {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        ObjectNode done = data.putObject("done");
        new TreeMap<>(now.done()).forEach((lesson, at) -> done.put(lesson, at.toString()));
        texts(data.putArray("known"), now.known());
        data.put("broken", now.broken());
        ObjectNode answers = data.putObject("answers");
        new TreeMap<>(now.answers()).forEach((question, answer) ->
                answers.putObject(question).put("streak", answer.streak()).put("at", answer.at().toString()));
        data.put("asked", now.asked());
        data.put("goal", now.goal());
        data.put("offers", now.offers());
        texts(data.putArray("offered"), now.offered());
        texts(data.putArray("skills"), now.skills());
        return data;
    }

    private static void texts(ArrayNode array, Collection<String> texts) {
        new TreeSet<>(texts).forEach(array::add);
    }

    /** Whatever is missing or unreadable counts as not known; the rest is kept. */
    private static SchoolProgress progress(JsonNode data) {
        Map<String, Instant> done = new HashMap<>();
        data.path("done").fields().forEachRemaining(field -> {
            Instant at = instant(field.getValue());
            if (at != null) done.put(field.getKey(), at);
        });
        Map<String, SchoolProgress.Answer> answers = new HashMap<>();
        data.path("answers").fields().forEachRemaining(field -> {
            Instant at = instant(field.getValue().path("at"));
            if (at != null) answers.put(field.getKey(), new SchoolProgress.Answer(field.getValue().path("streak").asInt(), at));
        });
        return new SchoolProgress(done, texts(data.path("known")), data.path("broken").asText(""), answers, data.path("asked").asBoolean(false),
                data.path("goal").asInt(-1), data.path("offers").asBoolean(true), texts(data.path("offered")), texts(data.path("skills")));
    }

    private static Set<String> texts(JsonNode array) {
        Set<String> texts = new LinkedHashSet<>();
        array.forEach(text -> texts.add(text.asText()));
        return texts;
    }

    private static Instant instant(JsonNode text) {
        try {
            return Instant.parse(text.asText());
        } catch (RuntimeException unreadable) {
            return null;
        }
    }
}
