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

    @Test void theLastOneCountsAndOnlyItsBeginning() throws IOException {
        crashed("hs_err_pid1.log", Duration.ofDays(2), "# older");
        crashed("hs_err_pid22.log", Duration.ofHours(1), "# A fatal error\n# in the graphics driver\n\n---------------  P R O C E S S  ---------------\n\nUSERNAME=demo\n");
        crashed("other.log", Duration.ZERO, "something else");
        CrashFile found = CrashFile.newest(List.of(folder.resolve("missing"), folder), NOW.minus(CrashFile.BACK)).orElseThrow();
        assertEquals(NOW.minus(Duration.ofHours(1)), found.time());
        assertEquals(List.of("# A fatal error", "# in the graphics driver", ""), found.lines());
    }

    @Test void whatIsLongAgoIsNotTold() throws IOException {
        crashed("hs_err_pid1.log", Duration.ofDays(8), "# older");
        assertTrue(CrashFile.newest(List.of(folder), NOW.minus(CrashFile.BACK)).isEmpty());
    }
}
