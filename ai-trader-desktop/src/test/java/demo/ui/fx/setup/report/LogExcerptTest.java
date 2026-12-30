package demo.ui.fx.setup.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogExcerptTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 30, 9, 0, 0);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    @TempDir Path folder;

    private static String line(LocalDateTime time, String message) {
        return TIME.format(time) + " INFO    demo.Part: " + message;
    }

    private void write(String name, int age, List<String> lines) throws IOException {
        Path file = Files.write(folder.resolve(name), lines);
        Files.setLastModifiedTime(file, FileTime.from(Instant.EPOCH.plus(Duration.ofDays(100 - age))));
    }

    /** @param every so far apart, the last one at {@code last} */
    private static List<String> lines(String message, int number, LocalDateTime last, Duration every) {
        return IntStream.range(0, number).mapToObj(i -> line(last.minus(every.multipliedBy(number - 1 - i)), message + " " + i)).toList();
    }

    @Test void theLastDayFromAllFilesInOrder() throws IOException {
        write("aitrader-1.log", 2, lines("before", 500, NOW.minusHours(20), Duration.ofMinutes(1)));
        write("aitrader-0.log", 1, lines("after", 300, NOW, Duration.ofMinutes(1)));
        write("aitrader-0.log.lck", 0, List.of("no log"));
        List<String> read = LogExcerpt.read(folder, NOW);
        // 24 hours back is four hours before the last line of the older file.
        assertEquals(241 + 300, read.size());
        assertTrue(read.getFirst().endsWith("before 259"), read.getFirst());
        assertTrue(read.getLast().endsWith("after 299"), read.getLast());
    }

    @Test void whatHasNoTimeBelongsToTheLineAbove() throws IOException {
        List<String> written = List.of(line(NOW.minusDays(3), "long ago"), "    at demo.Part.old(Part.java:1)",
                line(NOW.minusMinutes(1), "broke"), "java.lang.IllegalStateException", "    at demo.Part.now(Part.java:2)");
        write("aitrader-0.log", 0, java.util.stream.Stream.concat(lines("quiet", LogExcerpt.LEAST, NOW.minusDays(9), Duration.ofSeconds(1)).stream(),
                java.util.stream.Stream.concat(written.stream(), lines("then", LogExcerpt.LEAST, NOW, Duration.ZERO).stream())).toList());
        List<String> read = LogExcerpt.read(folder, NOW);
        assertEquals(written.subList(2, 5), read.subList(0, 3));
        assertEquals(3 + LogExcerpt.LEAST, read.size());
    }

    @Test void aQuietDayBringsOlderLines() throws IOException {
        write("aitrader-0.log", 0, java.util.stream.Stream.concat(lines("last week", 1000, NOW.minusDays(7), Duration.ofSeconds(1)).stream(),
                java.util.stream.Stream.of(line(NOW, "started"))).toList());
        List<String> read = LogExcerpt.read(folder, NOW);
        assertEquals(LogExcerpt.LEAST, read.size());
        assertTrue(read.getLast().endsWith("started"));
    }

    @Test void aBusyDayIsCutAtItsBeginning() throws IOException {
        write("aitrader-0.log", 0, lines("busy", LogExcerpt.MOST + 50, NOW, Duration.ofMillis(1)));
        List<String> read = LogExcerpt.read(folder, NOW);
        assertEquals(LogExcerpt.MOST + 1, read.size());
        assertTrue(read.getFirst().contains("weggelassen"), read.getFirst());
        assertTrue(read.getLast().endsWith("busy " + (LogExcerpt.MOST + 49)));
    }

    @Test void damagedCharactersAndEndlessLinesDoNotStopIt() throws IOException {
        Path file = folder.resolve("aitrader-0.log");
        Files.write(file, (line(NOW, "gr") + "").getBytes(StandardCharsets.UTF_8));
        Files.write(file, new byte[]{(byte) 0xfc, '\n'}, java.nio.file.StandardOpenOption.APPEND);
        Files.writeString(file, line(NOW, "x".repeat(50_000)) + "\n", java.nio.file.StandardOpenOption.APPEND);
        List<String> read = LogExcerpt.read(folder, NOW);
        assertEquals(2, read.size());
        assertTrue(read.get(1).length() < 3_100 && read.get(1).endsWith("…"));
    }

    @Test void withoutALogThereIsNothing() throws IOException {
        assertEquals(List.of(), LogExcerpt.read(folder.resolve("missing"), NOW));
        assertEquals(List.of(), LogExcerpt.read(folder, NOW));
    }

    @Test void theLastCrashWithoutItsLists() throws IOException {
        Path other = Files.createDirectory(folder.resolve("tmp"));
        Instant now = Instant.parse("2026-12-30T08:00:00Z");
        crash(folder.resolve("hs_err_pid12.log"), now.minusSeconds(7_000), "first");
        crash(other.resolve("hs_err_pid900.log"), now.minusSeconds(600), "second");
        crash(other.resolve("replay_pid900.log"), now, "no crash file");
        CrashFile newest = CrashFile.newest(List.of(folder, other, folder.resolve("missing")), now.minus(CrashFile.BACK)).orElseThrow();
        assertEquals(now.minusSeconds(600), newest.time());
        assertEquals(List.of("# second", "---------------  T H R E A D  ---------------", "C  [demo.dll+0x1]"), newest.lines());
        assertTrue(CrashFile.newest(List.of(folder, other), now.minusSeconds(60)).isEmpty());
    }

    private static void crash(Path file, Instant time, String what) throws IOException {
        Files.write(file, List.of("# " + what, "---------------  T H R E A D  ---------------", "C  [demo.dll+0x1]",
                "---------------  P R O C E S S  ---------------", "Environment Variables:"));
        Files.setLastModifiedTime(file, FileTime.from(time));
    }
}
