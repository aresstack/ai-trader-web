package demo.ui.fx.setup.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What Java leaves behind when it breaks off with the whole program. */
class CrashFileTest {
    private static final Instant NOW = Instant.parse("2026-03-02T12:00:00Z");
    @TempDir Path folder;

    private void crashed(String name, Duration ago, String text) throws IOException {
        Path file = Files.writeString(folder.resolve(name), text);
        Files.setLastModifiedTime(file, FileTime.from(NOW.minus(ago)));
    }

    private static final String OURS = "Command Line: --enable-preview demo.ui.fx.AiTraderDesktop --demo\n";

    @Test void theLastOneCountsAndOnlyItsBeginning() throws IOException {
        Path other = Files.createDirectory(folder.resolve("tmp"));
        List<Path> places = List.of(folder.resolve("missing"), folder, other);
        crashed("hs_err_pid1.log", Duration.ofDays(2), "# older\n" + OURS);
        crashed("tmp/hs_err_pid22.log", Duration.ofHours(1), "# A fatal error\n" + OURS + "\n---------------  P R O C E S S  ---------------\n\nUSERNAME=demo\n");
        crashed("other.log", Duration.ZERO, "something else");
        crashed("tmp/replay_pid22.log", Duration.ZERO, "# belongs to the crash, but is none\n" + OURS);
        CrashFile found = CrashFile.newest(places, NOW.minus(CrashFile.BACK)).orElseThrow();
        assertEquals(NOW.minus(Duration.ofHours(1)), found.time());
        assertEquals(List.of("# A fatal error", OURS.strip(), ""), found.lines());
        assertTrue(CrashFile.newest(places, NOW.minus(Duration.ofMinutes(1))).isEmpty());
    }

    /** Whatever runs in Java on this computer writes such files, to the same folder for temporary files. */
    @Test void theCrashOfAnotherProgramIsNotThisOnes() throws IOException {
        crashed("hs_err_pid1.log", Duration.ofHours(1), "# another program\nCommand Line: -Xmx2g org.example.Editor C:\\Projekte\\ai-trader-web\n");
        crashed("hs_err_pid2.log", Duration.ofHours(2), "# broken off while it was written\n");
        assertTrue(CrashFile.newest(List.of(folder), NOW.minus(CrashFile.BACK)).isEmpty());
        for (String own : List.of("demo.ui.fx.AiTraderDesktop", "C:\\Users\\demo\\Downloads\\AiTrader (1).jar", "-Dai-trader.relaunched=true C:\\demo\\renamed.jar")) {
            crashed("hs_err_pid3.log", Duration.ofHours(3), "# this program\nCommand Line: --enable-preview " + own + "\n");
            assertEquals("# this program", CrashFile.newest(List.of(folder), NOW.minus(CrashFile.BACK)).orElseThrow().lines().getFirst(), own);
        }
    }

    @Test void whatIsLongAgoIsNotTold() throws IOException {
        crashed("hs_err_pid1.log", Duration.ofDays(8), "# older\n" + OURS);
        assertTrue(CrashFile.newest(List.of(folder), NOW.minus(CrashFile.BACK)).isEmpty());
    }
}
