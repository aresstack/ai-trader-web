package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonSelectionPolicyStoreTest {
    @TempDir Path home;

    @Test void everythingIsReadAsItWasStored() {
        Path file = home.resolve("defaults.json");
        SelectionPolicy policy = SelectionPolicy.defaults("FRA").withPreferredExchange("TDG").remember("DEMO1", "XTR")
                .withChartVenuePreselection(false, List.of("XTR")).withPerspectiveExchange("p1", "MUN");
        new JsonSelectionPolicyStore(file).save(policy);
        assertEquals(policy, new JsonSelectionPolicyStore(file).load().orElseThrow());
    }

    @Test void aPreferredVenueStoredByAnEarlierVersionIsTakenOver() throws Exception {
        Path file = home.resolve("defaults.json");
        assertTrue(new JsonSelectionPolicyStore(file, "XTR").load().isEmpty(), "without a file there is nothing to add it to");
        // As it was written before the preferred venue belonged to it.
        Files.writeString(file, "{\"schemaVersion\": 1, \"globalExchange\": \"FRA\", \"rules\": [{\"instrumentType\": \"Aktie\", \"exchangeId\": \"FRA\"}]}");
        assertEquals("", new JsonSelectionPolicyStore(file).load().orElseThrow().preferredExchange());
        SelectionPolicy policy = new JsonSelectionPolicyStore(file, "XTR").load().orElseThrow();
        assertEquals("XTR", policy.preferredExchange());
        assertEquals(1, policy.rules().size());

        // From the first change on the file decides, also when the choice was taken back.
        new JsonSelectionPolicyStore(file, "XTR").save(policy.withPreferredExchange(""));
        assertEquals("", new JsonSelectionPolicyStore(file, "XTR").load().orElseThrow().preferredExchange());
    }
}
