package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.news.NewsInGerman.Kept;
import com.aresstack.aitrader.application.news.NewsInGerman.Store;
import com.aresstack.aitrader.application.news.NewsInGerman.Texts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Keeps the switch for news in German in {@code german.json} and what was translated in {@code cache/german.json}. The
 * translations can be asked for again, so they stay out of the daily backup.
 */
final class GermanNewsFiles implements Store {
    private final VersionedJsonFile choice;
    private final VersionedJsonFile texts;

    GermanNewsFiles(Path folder) {
        choice = new VersionedJsonFile(folder.resolve("german.json"), 1, "1.0.0", null);
        texts = new VersionedJsonFile(folder.resolve("cache").resolve("german.json"), 1, "1.0.0", null);
    }

    @Override public boolean on() {
        return choice.read().map(data -> data.path("on").asBoolean(true)).orElse(true);
    }

    @Override public void on(boolean wanted) {
        choice.write(VersionedJsonFile.mapper().createObjectNode().put("on", wanted));
    }

    @Override public Texts load() {
        return texts.read().map(data -> new Texts(read(data.path("headlines")), read(data.path("summaries")))).orElseGet(Texts::none);
    }

    @Override public void save(Texts kept) {
        ObjectNode data = VersionedJsonFile.mapper().createObjectNode();
        write(data.putObject("headlines"), kept.headlines());
        write(data.putObject("summaries"), kept.summaries());
        texts.write(data);
    }

    private static Map<String, Kept> read(JsonNode node) {
        Map<String, Kept> kept = new HashMap<>();
        node.fields().forEachRemaining(entry -> {
            try {
                kept.put(entry.getKey(), new Kept(entry.getValue().path("de").asText(""), Instant.parse(entry.getValue().path("at").asText())));
            } catch (DateTimeException damaged) {
                // Asked for again when it is on screen.
            }
        });
        return kept;
    }

    private static void write(ObjectNode node, Map<String, Kept> kept) {
        kept.forEach((original, german) -> node.putObject(original).put("de", german.german()).put("at", german.at().toString()));
    }
}
