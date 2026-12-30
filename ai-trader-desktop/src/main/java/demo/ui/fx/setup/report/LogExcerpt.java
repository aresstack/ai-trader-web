package demo.ui.fx.setup.report;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The part of the program's log that goes into a problem report: the last day, and what was written before that where a
 * day holds next to nothing. The program goes on writing while it is read.
 */
final class LogExcerpt {
    static final Duration BACK = Duration.ofHours(24);
    /** Who opens the program only to report what happened last week finds little from today. */
    static final int LEAST = 300;
    static final int MOST = 20_000;
    /** A line that is longer is a table or a page somebody has logged. */
    private static final int WIDEST = 3_000;
    /** The numbered files that take turns; a second program that runs writes to one of the same name with another number behind. */
    private static final Pattern FILE = Pattern.compile("aitrader-\\d+\\.log(?:\\.\\d+)?");
    private static final Pattern ENTRY = Pattern.compile("(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})\\.\\d{3} .*");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** What was written at one moment: a line with its time, and what follows without one, e.g. a stack trace. */
    private record Entry(LocalDateTime time, List<String> lines) {
    }

    private LogExcerpt() {
    }

    /**
     * @param folder where the log is written
     * @return the oldest line first; empty where nothing was written
     */
    static List<String> read(Path folder, LocalDateTime now) throws IOException {
        if (!Files.isDirectory(folder)) return List.of();
        List<Entry> entries = new ArrayList<>();
        for (Path file : files(folder)) entries(file, entries);
        List<Entry> recent = entries.stream().filter(entry -> !entry.time().isBefore(now.minus(BACK))).toList();
        if (size(recent) < LEAST) recent = last(entries, LEAST);
        boolean more = size(recent) > MOST;
        if (more) recent = last(recent, MOST);
        List<String> lines = new ArrayList<>();
        if (more) lines.add("(Was davor geschrieben wurde, ist weggelassen.)");
        for (Entry entry : recent) lines.addAll(entry.lines());
        return lines;
    }

    /** The file written last comes last. */
    private static List<Path> files(Path folder) throws IOException {
        Map<Path, FileTime> written = new TreeMap<>(Comparator.reverseOrder());
        try (Stream<Path> found = Files.list(folder)) {
            for (Path file : found.filter(path -> FILE.matcher(path.getFileName().toString()).matches()).toList()) {
                written.put(file, Files.getLastModifiedTime(file));
            }
        }
        return written.entrySet().stream().sorted(Map.Entry.comparingByValue()).map(Map.Entry::getKey).toList();
    }

    private static void entries(Path file, List<Entry> entries) throws IOException {
        Entry current = null;
        // A character cut in half where the file was changed must not keep the rest from being read.
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                LocalDateTime time = time(line);
                if (time != null || current == null) {
                    current = new Entry(time != null ? time : LocalDateTime.MIN, new ArrayList<>());
                    entries.add(current);
                }
                current.lines().add(line.length() <= WIDEST ? line : line.substring(0, WIDEST) + " …");
            }
        }
    }

    private static LocalDateTime time(String line) {
        Matcher entry = ENTRY.matcher(line);
        if (!entry.matches()) return null;
        try {
            return LocalDateTime.parse(entry.group(1), TIME);
        } catch (DateTimeParseException none) {
            return null;
        }
    }

    private static int size(List<Entry> entries) {
        return entries.stream().mapToInt(entry -> entry.lines().size()).sum();
    }

    /** As many whole entries from the end as fit into so many lines. */
    private static List<Entry> last(List<Entry> entries, int lines) {
        int from = entries.size();
        for (int room = lines; from > 0; from--) {
            room -= entries.get(from - 1).lines().size();
            if (room < 0) break;
        }
        return entries.subList(from, entries.size());
    }
}
