package com.aresstack.aitrader.adapter.local.background;

import com.aresstack.aitrader.application.background.BackgroundModel.Kept;
import com.aresstack.aitrader.application.background.BackgroundModel.Limits;
import com.aresstack.aitrader.application.background.BackgroundModel.State;
import com.aresstack.aitrader.application.background.Spending;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** What language models cost and what they answered survives a restart. */
class BackgroundFilesTest {
    @TempDir Path folder;

    @Test
    void limitAndCostsComeBackAsTheyWere() {
        State state = new State(new Limits(false, 50), true, List.of(
                new Spending(LocalDate.of(2026, 12, 30), List.of(new Spending.Item("Tagesbericht", true, 2, 0.0123, true),
                        new Spending.Item("Gespräche mit den Beratern", false, 7, 0.2, false))),
                new Spending(LocalDate.of(2026, 12, 29), List.of())));
        new JsonSpendingStore(folder.resolve("ki.json")).save(state);
        assertEquals(state, new JsonSpendingStore(folder.resolve("ki.json")).load());
    }

    @Test
    void nothingYetAndDamagedPartsFallBackToTheDefaults() throws Exception {
        assertEquals(State.fresh(), new JsonSpendingStore(folder.resolve("ki.json")).load());
        Files.writeString(folder.resolve("ki.json"), "{\"schema\":1,\"data\":{\"centsPerDay\":-3,\"days\":[{\"day\":\"gestern\"},{\"day\":\"2026-12-30\",\"items\":[]}]}}");
        assertEquals(new State(new Limits(true, 0), false, List.of(Spending.none(LocalDate.of(2026, 12, 30)))), new JsonSpendingStore(folder.resolve("ki.json")).load());
    }

    @Test
    void anAnswerIsFoundAgainAndAnOldOneIsClearedOut() throws Exception {
        Path shelf = folder.resolve("answers");
        Kept kept = new Kept("Der Konzern senkt den Ausblick.", "fast/one", Instant.parse("2026-12-30T07:00:00Z"));
        new AnswerFiles(shelf).keep("abc", kept);
        assertEquals(Optional.of(kept), new AnswerFiles(shelf).find("abc"));
        assertEquals(Optional.empty(), new AnswerFiles(shelf).find("def"));
        Files.writeString(shelf.resolve("def.json"), "{ halb");
        assertEquals(Optional.empty(), new AnswerFiles(shelf).find("def"));

        Files.setLastModifiedTime(shelf.resolve("abc.json"), FileTime.from(Instant.now().minus(Duration.ofDays(61))));
        assertEquals(Optional.empty(), new AnswerFiles(shelf).find("abc"));
        try (Stream<Path> left = Files.list(shelf)) {
            assertFalse(left.anyMatch(file -> file.getFileName().toString().endsWith(".tmp")));
        }
    }
}
