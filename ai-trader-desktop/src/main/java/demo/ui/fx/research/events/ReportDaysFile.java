package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.ReportForecast;
import com.aresstack.aitrader.application.events.ReportForecast.Published;
import demo.ui.fx.workspace.AtomicFiles;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * The days on which companies published results as the official directory told them, one line per ticker: when it was
 * asked, then the days, newest first. Losing the file costs nothing but asking again.
 */
final class ReportDaysFile implements ReportForecast.Store {
    private final Path file;

    ReportDaysFile(Path file) {
        this.file = file;
    }

    @Override public Map<String, Published> load() {
        Map<String, Published> companies = new HashMap<>();
        if (!Files.isRegularFile(file)) return companies;
        Properties lines = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            lines.load(in);
        } catch (IOException | IllegalArgumentException unreadable) {
            return companies;
        }
        for (String symbol : lines.stringPropertyNames()) {
            String[] parts = lines.getProperty(symbol).strip().split(" +");
            try {
                companies.put(symbol, new Published(Instant.parse(parts[0]), Arrays.stream(parts).skip(1).map(LocalDate::parse).toList()));
            } catch (java.time.DateTimeException broken) {
                // One broken line does not cost the others.
            }
        }
        return companies;
    }

    @Override public void save(Map<String, Published> companies) {
        StringBuilder text = new StringBuilder();
        new TreeMap<>(companies).forEach((symbol, answer) -> {
            text.append(symbol).append('=').append(answer.readAt());
            answer.days().forEach(day -> text.append(' ').append(day));
            text.append('\n');
        });
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            try (Writer out = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                out.write(text.toString());
            }
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
