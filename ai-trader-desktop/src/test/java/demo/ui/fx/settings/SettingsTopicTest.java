package demo.ui.fx.settings;

import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The search in the title bar knows every page of the settings. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SettingsTopicTest {
    @TempDir Path directory;

    @Test void everyPageCanBeFound() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        FutureTask<Void> task = new FutureTask<>(() -> {
            SettingsFixture stores = new SettingsFixture(directory);
            compare(stores.pages());
            compare(new SettingsPages(stores.login, stores.accesses, stores.locators));
            return null;
        });
        Platform.runLater(task);
        task.get(60, TimeUnit.SECONDS);
    }

    /** A page without a line in {@link SettingsTopic} fails here: say there what can be set on it. */
    private static void compare(SettingsPages pages) {
        List<String> built = new ArrayList<>();
        for (SettingsPage page : pages.create()) {
            built.add(page.id() + " " + page.title());
            page.closed();
        }
        List<String> opened = new ArrayList<>();
        List<String> listed = new ArrayList<>();
        for (ProgramEntry entry : pages.entries(opened::add)) {
            entry.open();
            listed.add(opened.getLast() + " " + entry.title());
            assertFalse(entry.details().isBlank(), entry.title());
        }
        assertEquals(built, listed);
    }

    @Test void aSettingIsFoundByWhatOneCallsIt() {
        ProgramSearch search = new ProgramSearch();
        search.register("settings", 400, () -> SettingsTopic.ALL.stream().map(topic -> topic.entry(page -> { })).toList());
        for (List<String> pair : List.of(List.of("dunkel", "Darstellung"), List.of("schriftgröße", "Darstellung"), List.of("tastenkürzel", "Tastenkombinationen"),
                List.of("backup", "Sicherung"), List.of("lautsprecher", "Ton"), List.of("ruhezeit", "Meldungen"), List.of("api key", "Zugänge"),
                List.of("börsenplatz", "Handelsplatz"), List.of("einrichtung", "Allgemein"),
                List.of("stimme", "Berater"), List.of("tooltips", "Allgemein"), List.of("einstellung chart", "Chart"))) {
            assertEquals(pair.get(1), search.find(pair.get(0)).getFirst().entry().title(), pair.get(0));
        }
    }
}
