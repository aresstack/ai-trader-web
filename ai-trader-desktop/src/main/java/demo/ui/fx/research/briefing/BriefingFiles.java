package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.briefing.Assessment;
import com.aresstack.aitrader.application.briefing.BriefingLayout;
import com.aresstack.aitrader.application.briefing.BriefingSources;
import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.SecurityNote;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What the page keeps on this computer: the notes, the advisors' strengths and weaknesses, the user's cards and
 * the last headlines of each security. Written in the background, so no click waits for the disk; what cannot be
 * read counts as not there.
 */
final class BriefingFiles {
    private static final Logger LOG = Logger.getLogger(BriefingFiles.class.getName());
    private static final Duration HEADLINES_KEPT = Duration.ofDays(30);

    /**
     * How the user wants the page.
     *
     * @param period the chart's period by its stable name; empty for the default
     */
    record View(BriefingLayout layout, String period) {
        static final View STANDARD = new View(BriefingLayout.STANDARD, "");
    }

    private final Path folder;
    private final Executor worker;
    private final VersionedJsonFile notes;
    private final VersionedJsonFile view;
    private final VersionedJsonFile assessments;
    private final Latest<List<SecurityNote>> notesToWrite;
    private final Latest<View> viewToWrite;
    private final Latest<Map<String, Assessment>> assessmentsToWrite;

    BriefingFiles(Path folder, Executor worker) {
        this.folder = folder;
        this.worker = worker;
        notes = file("notes.json");
        view = file("view.json");
        assessments = file("strengths.json");
        notesToWrite = new Latest<>(state -> write(notes, list("notes", state)));
        viewToWrite = new Latest<>(state -> write(view, data(state)));
        assessmentsToWrite = new Latest<>(state -> write(assessments, mapper().valueToTree(state)));
    }

    private VersionedJsonFile file(String name) {
        return new VersionedJsonFile(folder.resolve(name), 1, "stock-briefing/1", null);
    }

    private static ObjectMapper mapper() {
        return VersionedJsonFile.mapper();
    }

    // ── Notes ─────────────────────────────────────────────────

    SecurityNotes.Store notes() {
        return new SecurityNotes.Store() {
            @Override public List<SecurityNote> load() {
                return each(notes.read().map(data -> data.path("notes")).orElse(null), SecurityNote.class);
            }

            @Override public void save(List<SecurityNote> state) {
                notesToWrite.offer(state);
            }
        };
    }

    // ── The user's cards ──────────────────────────────────────

    View view() {
        return view.read().map(data -> new View(BriefingLayout.of(names(data.path("order")), names(data.path("hidden"))), data.path("period").asText("")))
                .orElse(View.STANDARD);
    }

    void save(View state) {
        viewToWrite.offer(state);
    }

    private static ObjectNode data(View state) {
        ObjectNode data = mapper().createObjectNode();
        data.set("order", mapper().valueToTree(state.layout().orderNames()));
        data.set("hidden", mapper().valueToTree(state.layout().hiddenNames()));
        data.put("period", state.period());
        return data;
    }

    private static Collection<String> names(JsonNode list) {
        List<String> names = new ArrayList<>();
        list.forEach(name -> names.add(name.asText()));
        return names;
    }

    // ── Strengths and weaknesses written by an advisor ────────

    Map<String, Assessment> assessments() {
        Map<String, Assessment> read = new LinkedHashMap<>();
        assessments.read().ifPresent(data -> data.properties().forEach(entry -> {
            Assessment assessment = one(entry.getValue(), Assessment.class);
            if (assessment != null) read.put(entry.getKey(), assessment);
        }));
        return read;
    }

    void saveAssessments(Map<String, Assessment> state) {
        assessmentsToWrite.offer(new LinkedHashMap<>(state));
    }

    // ── Headlines ─────────────────────────────────────────────

    /** One small file for each security, so reading the news of one never rewrites the others. */
    BriefingSources.Headlines headlines() {
        Path place = folder.resolve("headlines");
        worker.execute(() -> forgetOld(place));
        return new BriefingSources.Headlines() {
            @Override public List<NewsRanking.Ranked> load(String key) {
                return each(of(place, key).read().map(data -> data.path("headlines")).orElse(null), NewsRanking.Ranked.class);
            }

            @Override public void save(String key, List<NewsRanking.Ranked> state) {
                write(of(place, key), list("headlines", state));
            }
        };
    }

    private VersionedJsonFile of(Path place, String key) {
        String name = key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        return new VersionedJsonFile(place.resolve((name.isBlank() ? "other" : name) + ".json"), 1, "stock-briefing/1", null);
    }

    private static void forgetOld(Path place) {
        if (!Files.isDirectory(place)) return;
        Instant limit = Instant.now().minus(HEADLINES_KEPT);
        try (DirectoryStream<Path> files = Files.newDirectoryStream(place)) {
            for (Path file : files) if (Files.getLastModifiedTime(file).toInstant().isBefore(limit)) Files.deleteIfExists(file);
        } catch (IOException | RuntimeException unreadable) {
            LOG.log(Level.FINE, "Old headlines stay.", unreadable);
        }
    }

    // ── Reading and writing ───────────────────────────────────

    private static ObjectNode list(String name, List<?> state) {
        ObjectNode data = mapper().createObjectNode();
        ArrayNode entries = data.putArray(name);
        state.forEach(entry -> entries.add(mapper().valueToTree(entry)));
        return data;
    }

    private static <T> List<T> each(JsonNode list, Class<T> type) {
        List<T> read = new ArrayList<>();
        if (list != null) list.forEach(entry -> {
            T value = one(entry, type);
            if (value != null) read.add(value);
        });
        return read;
    }

    /** An entry this version cannot read is passed over; the others are still there. */
    private static <T> T one(JsonNode entry, Class<T> type) {
        try {
            return mapper().readerFor(type).without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(entry);
        } catch (IOException | RuntimeException unreadable) {
            LOG.log(Level.FINE, "An entry could not be read.", unreadable);
            return null;
        }
    }

    private static void write(VersionedJsonFile file, JsonNode data) {
        try {
            file.write(data);
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, file.file().getFileName() + " could not be written.", failure);
        }
    }

    /** Writes the newest state in the background; a state that is overtaken meanwhile is never written. */
    private final class Latest<T> {
        private final AtomicReference<T> waiting = new AtomicReference<>();
        private final Consumer<T> write;

        private Latest(Consumer<T> write) {
            this.write = write;
        }

        private void offer(T state) {
            if (waiting.getAndSet(state) == null) worker.execute(this::flush);
        }

        private synchronized void flush() {
            T state = waiting.getAndSet(null);
            if (state != null) write.accept(state);
        }
    }
}
