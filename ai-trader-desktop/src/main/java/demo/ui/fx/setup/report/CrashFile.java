package demo.ui.fx.setup.report;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * What Java writes when it breaks off together with the whole program, e.g. because of a fault in the graphics driver.
 * Nothing of that is in the program's own log.
 *
 * @param time  when it happened
 * @param lines the beginning of the file: what broke off and where
 */
record CrashFile(Instant time, List<String> lines) {
    /** Longer ago it has been told or does not matter. */
    static final Duration BACK = Duration.ofDays(7);
    private static final int MOST = 250;
    /** From here on the file lists every thread, the memory and the environment. */
    private static final String REST = "P R O C E S S";

    CrashFile {
        lines = List.copyOf(lines);
    }

    /** Java writes it where the program was started, or to the folder for temporary files if it may not write there. */
    static List<Path> usualPlaces() {
        return List.of(Path.of("").toAbsolutePath(), Path.of(System.getProperty("java.io.tmpdir")));
    }

    /** The last one written since then. A file nobody can read is none. */
    static Optional<CrashFile> newest(Collection<Path> folders, Instant since) {
        Path newest = null;
        Instant written = since;
        for (Path folder : folders) {
            try (Stream<Path> files = Files.list(folder)) {
                for (Path file : files.filter(path -> path.getFileName().toString().matches("hs_err_pid\\d+\\.log")).toList()) {
                    Instant time = Files.getLastModifiedTime(file).toInstant();
                    if (time.isBefore(written)) continue;
                    newest = file;
                    written = time;
                }
            } catch (IOException | RuntimeException unreadable) {
                // Then there is nothing to tell from this folder.
            }
        }
        if (newest == null) return Optional.empty();
        try {
            return Optional.of(new CrashFile(written, beginning(newest)));
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private static List<String> beginning(Path file) throws IOException {
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8))) {
            for (String line; lines.size() < MOST && (line = reader.readLine()) != null && !line.contains(REST); ) lines.add(line);
        }
        return lines;
    }
}
