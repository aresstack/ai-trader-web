package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.news.story.NewsLook;
import com.aresstack.aitrader.application.news.story.NewsLook.State;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Remembers in a small file when the user last had the news in front of them and what they opened since. It is written
 * in the background, the newest state only, because the news tell it on the interface thread.
 */
final class NewsLookFile implements NewsLook.Store {
    private final VersionedJsonFile file;
    private final AtomicReference<State> waiting = new AtomicReference<>();

    NewsLookFile(Path file) {
        this.file = new VersionedJsonFile(file, 1, "1.0.0", null);
    }

    @Override public Optional<State> load() {
        return file.read().map(data -> {
            Set<String> opened = new LinkedHashSet<>();
            for (JsonNode id : data.path("opened")) opened.add(id.asText());
            return new State(instant(data, "before"), instant(data, "last"), opened);
        });
    }

    @Override public void save(State state) {
        // Whoever is about to write takes the newest state along.
        if (waiting.getAndSet(state) == null) Thread.ofVirtual().name("news-look").start(this::write);
    }

    private synchronized void write() {
        State state = waiting.getAndSet(null);
        if (state == null) return;
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        if (state.before() != null) data.put("before", state.before().toString());
        if (state.last() != null) data.put("last", state.last().toString());
        ArrayNode opened = data.putArray("opened");
        state.opened().forEach(opened::add);
        try {
            file.write(data);
        } catch (RuntimeException failure) {
            System.getLogger(NewsLookFile.class.getName()).log(System.Logger.Level.WARNING, "Letztes Hinsehen nicht gemerkt", failure);
        }
    }

    private static Instant instant(JsonNode data, String name) {
        try {
            return data.hasNonNull(name) ? Instant.parse(data.path(name).asText()) : null;
        } catch (DateTimeException damaged) {
            return null;
        }
    }
}
