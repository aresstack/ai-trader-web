package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.SubscriptionStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** The news subscriptions in {@code subscriptions.json}; an entry that cannot be read is left out, the rest stays. */
final class SubscriptionSettings implements SubscriptionStore {
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final Path file;

    SubscriptionSettings(Path file) {
        this.file = file;
    }

    @Override public synchronized List<NewsSubscription> load() {
        List<NewsSubscription> result = new ArrayList<>();
        if (file == null || !Files.isRegularFile(file)) return result;
        try {
            for (JsonNode node : json.readTree(file.toFile()).path("subscriptions")) {
                try {
                    result.add(new NewsSubscription(node.path("id").asText(""),
                            NewsSubscription.Kind.valueOf(node.path("kind").asText("FEED")), node.path("label").asText(""),
                            node.path("address").asText(""), node.path("query").asText(""), node.path("engine").asText(""),
                            node.path("purpose").asText(""), node.path("createdBy").asText(""),
                            Instant.parse(node.path("createdAt").asText(""))));
                } catch (RuntimeException damaged) {
                    // One unreadable entry does not cost the others.
                }
            }
        } catch (IOException | RuntimeException damaged) {
            // Start without subscriptions; the next change writes a fresh file.
        }
        return result;
    }

    @Override public synchronized void save(List<NewsSubscription> subscriptions) {
        if (file == null) return;
        try {
            ObjectNode root = json.createObjectNode();
            root.put("schema", 1);
            ArrayNode list = root.putArray("subscriptions");
            for (NewsSubscription subscription : subscriptions) {
                list.addObject().put("id", subscription.id()).put("kind", subscription.kind().name())
                        .put("label", subscription.label()).put("address", subscription.address())
                        .put("query", subscription.query()).put("engine", subscription.engine())
                        .put("purpose", subscription.purpose()).put("createdBy", subscription.createdBy())
                        .put("createdAt", subscription.createdAt().toString());
            }
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            json.writeValue(temporary.toFile(), root);
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            java.util.logging.Logger.getLogger(SubscriptionSettings.class.getName()).warning("Abos konnten nicht gespeichert werden.");
        }
    }
}
