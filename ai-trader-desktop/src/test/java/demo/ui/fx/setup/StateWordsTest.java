package demo.ui.fx.setup;

import com.aresstack.aitrader.application.backup.BackupState;
import com.aresstack.aitrader.application.backup.PartContent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Times, sizes and amounts as the user reads them. */
class StateWordsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant NOW = Instant.parse("2026-03-16T08:12:30Z");

    @Test void aTimeIsNamedFromToday() {
        assertEquals("heute 09:12", when("2026-03-16T08:12:30Z"));
        assertEquals("gestern 23:59", when("2026-03-15T22:59:00Z"));
        assertEquals("Sa 14.03. 10:00", when("2026-03-14T09:00:00Z"));
        assertEquals("14.03.2025 10:00", when("2025-03-14T09:00:00Z"));
        assertEquals("17.03.2026 10:00", when("2026-03-17T09:00:00Z"), "a clock that was wrong");
    }

    @Test void whatIsSpecialAboutAStateStandsBesideIt() {
        assertEquals("heute 09:12", entry(BackupState.Reason.DAILY, true));
        assertEquals("heute 09:12", entry(BackupState.Reason.ASKED, true));
        assertEquals("heute 09:12 · vor dem Zurückholen", entry(BackupState.Reason.BEFORE_RESTORE, true));
        assertEquals("heute 09:12 · anderer Rechner", entry(BackupState.Reason.DAILY, false));
    }

    @Test void sizesAndAmountsAreRounded() {
        assertEquals("1 KB", StateWords.size(10));
        assertEquals("340 KB", StateWords.size(340 * 1024));
        assertEquals("1,2 MB", StateWords.size(1_258_291));
        assertEquals("1 Liste", StateWords.amount(1, "Liste", "Listen"));
        assertEquals("1.234 Werte", StateWords.amount(1234, "Wert", "Werte"));
        assertEquals("1 These", StateWords.together(StateWords.amount(1, "These", "Thesen"), StateWords.amount(0, "Bericht", "Berichte")));
        assertEquals("leer", StateWords.together(StateWords.amount(0, "These", "Thesen")));
    }

    @Test void whereNobodyCountsTheLastChangeIsNamed() {
        assertEquals("3 Listen", StateWords.content(new PartContent(1, 1, NOW, "3 Listen", "a"), NOW, BERLIN));
        assertEquals("geändert heute 09:12", StateWords.content(new PartContent(1, 1, NOW, "", "a"), NOW, BERLIN));
        assertEquals("vorhanden", StateWords.content(new PartContent(1, 1, Instant.EPOCH, "", "a"), NOW, BERLIN));
    }

    @Test void theVersionOfAWorkingCopyIsItsCommit(@TempDir Path folder) throws Exception {
        Path git = Files.createDirectories(folder.resolve("copy/.git/refs/heads"));
        Path inside = Files.createDirectories(folder.resolve("copy/module/src"));
        Files.writeString(folder.resolve("copy/.git/HEAD"), "ref: refs/heads/main\n");
        assertEquals(Optional.empty(), ProgramVersion.commit(inside), "no commit yet");
        Files.writeString(folder.resolve("copy/.git/packed-refs"), "# pack-refs\n0123456789abcdef refs/heads/main\n");
        assertEquals(Optional.of("01234567 (main)"), ProgramVersion.commit(inside));
        Files.writeString(git.resolve("main"), "fedcba9876543210\n");
        assertEquals(Optional.of("fedcba98 (main)"), ProgramVersion.commit(inside));
        Files.writeString(folder.resolve("copy/.git/HEAD"), "aaaabbbbccccdddd\n");
        assertEquals(Optional.of("aaaabbbb"), ProgramVersion.commit(inside));
    }

    private static String when(String time) {
        return StateWords.when(Instant.parse(time), NOW, BERLIN);
    }

    private static String entry(BackupState.Reason reason, boolean own) {
        return StateWords.entry(new BackupState(Path.of("a.zip"), NOW, reason, own, 1, Map.of(), List.of()), NOW, BERLIN);
    }
}
