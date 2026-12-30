package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.NewsInGerman.Kept;
import com.aresstack.aitrader.application.news.NewsInGerman.Texts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Translations cost credit, so they are kept; the switch belongs to the backup, the texts do not. */
class GermanNewsFilesTest {
    private static final Instant NOW = Instant.parse("2026-12-30T07:00:00Z");

    @TempDir Path folder;

    @Test
    void theSwitchAndTheTextsComeBack() {
        GermanNewsFiles files = new GermanNewsFiles(folder);
        assertTrue(files.on(), "German until the user says otherwise");
        assertEquals(Texts.none(), files.load());
        files.on(false);
        Texts texts = new Texts(Map.of("Demo Chip \"beats\" estimates", new Kept("Demo Chip übertrifft Erwartungen", NOW), "Demo", new Kept("", NOW)),
                Map.of("A long text.", new Kept("Ein langer Text.", NOW)));
        files.save(texts);

        GermanNewsFiles again = new GermanNewsFiles(folder);
        assertFalse(again.on());
        assertEquals(texts, again.load());
        assertTrue(Files.exists(folder.resolve("cache").resolve("german.json")));
    }

    @Test
    void aDamagedFileOnlyMeansAskingAgain() throws Exception {
        Files.createDirectories(folder.resolve("cache"));
        Files.writeString(folder.resolve("cache").resolve("german.json"), "{ not json");
        Files.writeString(folder.resolve("german.json"), "");
        GermanNewsFiles files = new GermanNewsFiles(folder);
        assertTrue(files.on());
        assertEquals(Texts.none(), files.load());
    }
}
