package demo.ui.fx.assistant;

import com.aresstack.aitrader.application.port.AccessKeyVault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The key is synthetic. */
class ModelSettingsTest {
    @TempDir Path directory;

    private static final class Vault implements AccessKeyVault {
        final Map<String, String> entries = new HashMap<>();

        @Override public Optional<String> read(String entry) {
            return Optional.ofNullable(entries.get(entry));
        }

        @Override public void store(String entry, String location, String key) {
            entries.put(entry, key);
        }

        @Override public List<String> titles() {
            return entries.keySet().stream().sorted().toList();
        }
    }

    @Test
    void aFreshInstallationPointsAtOpenRouterAndTheEntryOfThatNameButHasNoModel() {
        ModelSettings settings = new ModelSettings(directory.resolve("assistant/models.json"), new Vault());

        ModelSettings.Choice choice = settings.get();

        assertEquals("https://openrouter.ai/api/v1", choice.address());
        assertEquals("OpenRouter", choice.entry());
        assertFalse(choice.complete());
        assertFalse(choice.outsideResearch());
    }

    @Test
    void bothModelsAreStoredAndTheKeyComesFromTheVaultNeverFromTheFile() throws Exception {
        Path file = directory.resolve("assistant/models.json");
        Vault vault = new Vault();
        vault.entries.put("OpenRouter", "synthetic-key");
        ModelSettings settings = new ModelSettings(file, vault);

        settings.save("", "", "fast/one", "big/two", true, "");

        var access = new ModelSettings(file, vault).access();
        assertEquals("fast/one", access.model());
        assertEquals("big/two", access.workModel());
        assertEquals("synthetic-key", access.key());
        assertFalse(Files.readString(file).contains("synthetic-key"));
        assertEquals(List.of("OpenRouter"), settings.entries());
        assertTrue(settings.get().complete());
        assertTrue(new ModelSettings(file, vault).get().outsideResearch());
    }

    @Test
    void theResearchAdvisorCalculatesItselfUntilItsWorkIsHandedOverAnew() throws Exception {
        Path file = directory.resolve("models.json");
        Files.writeString(file, "{\"model\": \"fast/one\", \"outsideResearch\": true}");
        ModelSettings settings = new ModelSettings(file, new Vault());
        assertFalse(settings.get().outsideResearch(), "chosen before the advisor could calculate");
        assertEquals("fast/one", settings.get().model());

        settings.save("", "", "fast/one", "", true, "");
        assertTrue(settings.get().outsideResearch());
        assertFalse(Files.readString(file).contains("outsideResearch"));
    }

    @Test
    void onlyRecommendedModelsTheServiceOffersAreProposedInTheOrderOfTheRecommendation() {
        List<String> offered = List.of("zeta/other", "anthropic/claude-opus-5.6", "anthropic/claude-sonnet-5.6");

        assertEquals(List.of("anthropic/claude-sonnet-5.6", "anthropic/claude-opus-5.6"),
                ModelSettings.recommendedAmong(offered, ModelSettings.RECOMMENDED_WORK));
        assertEquals(List.of(), ModelSettings.recommendedAmong(offered, ModelSettings.RECOMMENDED_TALK));
    }

    @Test
    void theRecommendedModelsAreMarkedUntilAStarIsClickedAndSavingTheChoiceKeepsTheMarks() {
        ModelSettings settings = new ModelSettings(directory.resolve("assistant/models.json"), new Vault());
        assertTrue(settings.favourites().containsAll(ModelSettings.RECOMMENDED_TALK));
        assertTrue(settings.favourites().containsAll(ModelSettings.RECOMMENDED_WORK));

        settings.save("", "", "fast/one", "big/two", false, "");
        settings.saveFavourites(List.of("deepseek/deepseek-chat"));
        settings.save("", "", "fast/three", "big/two", false, "");

        assertEquals(List.of("deepseek/deepseek-chat"), settings.favourites());
        assertEquals("fast/three", settings.get().model());
        settings.saveFavourites(List.of());
        assertEquals(List.of(), settings.favourites(), "taking every star away is remembered too");
    }
}
