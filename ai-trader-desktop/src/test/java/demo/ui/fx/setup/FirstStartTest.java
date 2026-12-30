package demo.ui.fx.setup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The setup opens by itself on a new computer, goes on where it was left, and never bothers anybody who had the program before. */
class FirstStartTest {
    @TempDir Path folder;

    @Test
    void aFolderThatWasNeverUsedOffersTheSetupUntilItIsDone() {
        Path home = folder.resolve("new/.ai-trader");
        FirstStart.look(home);
        FirstStart start = FirstStart.open(home).orElseThrow();
        assertEquals("", start.step());

        start.at("data");
        FirstStart.look(home);
        assertEquals("data", FirstStart.open(home).orElseThrow().step(), "it goes on there after a restart");

        start.done();
        FirstStart.look(home);
        assertTrue(FirstStart.open(home).isEmpty());
    }

    @Test
    void whatTheProgramItselfOrAnInstallationLeavesThereDoesNotCount() throws IOException {
        write("logs/aitrader-0.log", "x");
        write("keepass/pairing.properties", "x");
        write("launcher.properties", "x");
        write("backup/AiTrader 2026-12-30.zip", "x");
        FirstStart.look(folder);
        assertTrue(FirstStart.open(folder).isPresent());
    }

    @Test
    void whoeverHadTheProgramBeforeIsLeftAlone() throws IOException {
        write("watchlists.xml", "<watchlists/>");
        FirstStart.look(folder);
        assertTrue(FirstStart.open(folder).isEmpty());
        // Decided once: also when that file goes one day.
        Files.delete(folder.resolve("watchlists.xml"));
        FirstStart.look(folder);
        assertTrue(FirstStart.open(folder).isEmpty());
    }

    @Test
    void withoutADecisionOrWithAnUnreadableOneNothingOpens() throws IOException {
        assertTrue(FirstStart.open(folder).isEmpty());
        write("setup.json", "{ not json");
        assertTrue(FirstStart.open(folder).isEmpty());
    }

    private void write(String name, String text) throws IOException {
        Path file = folder.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }
}
