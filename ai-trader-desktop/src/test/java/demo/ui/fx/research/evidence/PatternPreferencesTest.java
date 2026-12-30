package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.analysis.pattern.PatternTolerance;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatternPreferencesTest {
    @TempDir Path folder;
    private final PatternPreferences preferences = PatternPreferences.get();

    @AfterEach void normalAgain() {
        preferences.install(folder.resolve("nothing.json"));
        PatternRules.use(PatternSettings.defaults());
    }

    @Test void theChoiceHoldsAtOnceAndAfterARestart() throws IOException {
        Path file = folder.resolve("deeper/patterns.json");
        preferences.install(file);
        assertEquals(PatternSettings.defaults(), preferences.current());
        int[] told = {0};
        Runnable end = PatternRules.observe(() -> told[0]++);
        PatternSettings strict = PatternSettings.of(PatternStrictness.STRICT).with(PatternTolerance.DOJI_BODY, 0.12);
        preferences.save(strict);
        assertEquals(strict, PatternRules.inForce());
        assertEquals(1, told[0]);
        preferences.save(strict);
        assertEquals(1, told[0], "nothing has changed");
        end.run();

        // Only what differs is stored, so a better default reaches everything else.
        String stored = Files.readString(file);
        assertTrue(stored.contains("\"strict\"") && stored.contains("\"doji-body\" : 0.12"), stored);
        assertFalse(stored.contains("long-body"), stored);
        PatternRules.use(PatternSettings.defaults());
        preferences.install(file);
        assertEquals(strict, PatternRules.inForce());
    }

    @Test void theOrderOfTheListsIsKeptBesideTheTolerances() {
        Path file = folder.resolve("patterns.json");
        preferences.install(file);
        assertFalse(preferences.bestFirst(), "the catalogue's order until the user wants another one");
        PatternSettings strict = PatternSettings.of(PatternStrictness.STRICT);
        preferences.save(strict);
        preferences.bestFirst(true);
        preferences.install(folder.resolve("elsewhere.json"));
        assertFalse(preferences.bestFirst());
        assertEquals(PatternSettings.defaults(), preferences.current());

        preferences.install(file);
        assertTrue(preferences.bestFirst());
        assertEquals(strict, preferences.current());
        preferences.save(PatternSettings.defaults());
        preferences.install(file);
        assertTrue(preferences.bestFirst(), "other tolerances leave the order alone");
    }

    @Test void anUnusableFileLeavesTheNormalTolerances() throws IOException {
        Path file = folder.resolve("patterns.json");
        Files.writeString(file, "{ damaged");
        preferences.install(file);
        assertEquals(PatternSettings.defaults(), preferences.current());
        Files.writeString(file, """
                {"strictness": "unheard-of", "tolerances": {"gone": 3, "doji-body": 99, "long-body": "wide", "least-gap": 0.4}}""");
        preferences.install(file);
        assertEquals(PatternSettings.defaults().with(PatternTolerance.DOJI_BODY, PatternTolerance.DOJI_BODY.most())
                .with(PatternTolerance.LEAST_GAP, 0.4), preferences.current());
    }
}
