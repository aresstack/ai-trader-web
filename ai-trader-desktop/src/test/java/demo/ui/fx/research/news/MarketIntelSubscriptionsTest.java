package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The real wiring without any request: subscriptions are part of the installed sources and come back from their file. */
class MarketIntelSubscriptionsTest {
    @Test void subscriptionsAreInstalledListedAsASourceAndReadFromTheirFile(@TempDir Path folder) throws Exception {
        new SubscriptionSettings(folder.resolve("subscriptions.json")).save(List.of(new NewsSubscription("abo-4",
                NewsSubscription.Kind.SEARCH, "Zölle", "https://search.example.test/rss?q=tariffs", "tariffs", "google",
                "Chipwerte im Depot", "Berater Politik", Instant.parse("2026-12-29T03:00:00Z"))));
        Files.writeString(folder.resolve("subscriptions.json"), Files.readString(folder.resolve("subscriptions.json"))
                .replace("\"subscriptions\" : [ {", "\"subscriptions\" : [ { \"id\" : \"\" }, {"));
        MarketIntel intel = MarketIntel.get();
        try {
            intel.install(folder);
            assertEquals(1, intel.subscriptions().list().size(), "the damaged entry is left out, the other stays");
            NewsSubscription kept = intel.subscriptions().list().get(0);
            assertEquals("abo-4", kept.id());
            assertEquals("Berater Politik", kept.createdBy());
            assertEquals("Chipwerte im Depot", kept.purpose());
            assertTrue(intel.context().sources().stream().anyMatch(source -> source.id().equals("abo")));
            assertEquals("Abos", intel.news().labelOf("abo"));
        } finally {
            intel.uninstall();
        }
        assertNull(intel.subscriptions());
    }
}
