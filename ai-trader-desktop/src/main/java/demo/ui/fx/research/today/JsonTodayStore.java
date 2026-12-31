package demo.ui.fx.research.today;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodaySettings;
import com.aresstack.aitrader.application.today.TodayStore;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Keeps the start page between two starts in its folder: {@code page.json} for what the user arranged and
 * {@code cache/contents.json} for what the cards showed last, which no backup needs. Whatever cannot be read any more
 * is simply not there; a card then fills itself as on the first day.
 */
final class JsonTodayStore implements TodayStore {
    private static final System.Logger LOG = System.getLogger(JsonTodayStore.class.getName());
    private static final String CONTRACT = "1.0.0";
    /** Contents of another version of the program may have fields this one does not know. */
    private static final ObjectMapper MAPPER = VersionedJsonFile.mapper().copy().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final VersionedJsonFile page;
    private final VersionedJsonFile contents;

    JsonTodayStore(Path folder) {
        page = new VersionedJsonFile(folder.resolve("page.json"), 1, CONTRACT, null);
        contents = new VersionedJsonFile(folder.resolve("cache").resolve("contents.json"), 1, CONTRACT, null);
    }

    @Override public Optional<TodaySettings> settings() {
        return page.read().map(data -> {
            Map<String, List<String>> chosen = new LinkedHashMap<>();
            data.path("chosen").fields().forEachRemaining(field -> chosen.put(field.getKey(), texts(field.getValue())));
            return new TodaySettings(texts(data.path("order")), texts(data.path("hidden")), chosen, data.path("welcome").asBoolean(false));
        });
    }

    @Override public void save(TodaySettings settings) {
        ObjectNode data = MAPPER.createObjectNode();
        texts(data.putArray("order"), settings.order());
        texts(data.putArray("hidden"), settings.hidden());
        ObjectNode chosen = data.putObject("chosen");
        settings.chosen().forEach((card, keys) -> texts(chosen.putArray(card), keys));
        data.put("welcome", settings.welcome());
        write(page, data);
    }

    @Override public Map<String, Stored> contents() {
        Map<String, Stored> result = new LinkedHashMap<>();
        contents.read().ifPresent(data -> data.fields().forEachRemaining(field -> {
            try {
                TodayContent content = MAPPER.treeToValue(field.getValue().path("content"), TodayContent.class);
                Instant at = Instant.parse(field.getValue().path("at").asText());
                if (content != null) result.put(field.getKey(), new Stored(content, at));
            } catch (Exception outdated) {
                LOG.log(System.Logger.Level.DEBUG, "Der letzte Stand der Karte " + field.getKey() + " ist nicht mehr lesbar", outdated);
            }
        }));
        return result;
    }

    @Override public void save(Map<String, Stored> newest) {
        ObjectNode data = MAPPER.createObjectNode();
        newest.forEach((key, stored) -> {
            try {
                JsonNode content = MAPPER.valueToTree(stored.content());
                data.putObject(key).put("at", stored.at().toString()).set("content", content);
            } catch (RuntimeException unwritable) {
                // One card that cannot be kept takes no other with it.
                LOG.log(System.Logger.Level.WARNING, "Der letzte Stand der Karte " + key + " wurde nicht gespeichert", unwritable);
            }
        });
        write(contents, data);
    }

    private static void write(VersionedJsonFile file, JsonNode data) {
        try {
            file.write(data);
        } catch (RuntimeException unwritable) {
            // The page works without it; the next change tries again.
            LOG.log(System.Logger.Level.WARNING, "Der Stand der Startseite wurde nicht gespeichert", unwritable);
        }
    }

    private static List<String> texts(JsonNode array) {
        List<String> texts = new ArrayList<>();
        array.forEach(text -> texts.add(text.asText()));
        return texts;
    }

    private static void texts(ArrayNode array, List<String> texts) {
        texts.forEach(array::add);
    }
}
