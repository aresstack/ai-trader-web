package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceNeed;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is asked by itself after the start: what nobody has needed yet, and what costs more once a day only. */
class SourceChecksTest {
    private static final Instant NOW = Instant.parse("2026-12-30T08:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());

    private DataSources sources(Map<String, Instant> before) {
        DataSources sources = new DataSources(clock);
        sources.keepOutOfLog();
        for (var source : List.of(SourceCatalog.INFORMER, SourceCatalog.GDELT, SourceCatalog.MARKETAUX, SourceCatalog.TREASURY)) {
            sources.add(source, null, () -> {
                asked.add(source.id());
                sources.answered(source.id(), "Teil", 1, Duration.ZERO);
            });
        }
        sources.add(SourceCatalog.FINNHUB, () -> new SourceNeed(SourceNeed.Kind.KEY, "Schlüssel fehlt"), () -> asked.add("finnhub"));
        before.forEach(sources::deliveredBefore);
        return sources;
    }

    @Test void onlyWhatIsUnknownIsAsked() {
        DataSources sources = sources(Map.of("us-treasury", NOW.minusSeconds(60), "gdelt", NOW.minus(Duration.ofHours(2)),
                "marketaux", NOW.minus(Duration.ofHours(2)), "informer", NOW.minus(Duration.ofDays(2))));
        try (SourceChecks checks = new SourceChecks(sources, clock)) {
            checks.run();
        }
        // Delivered a minute ago: known. Marketaux allows few requests, two hours ago is enough. The key is missing: not asked.
        assertEquals(Set.of("gdelt", "informer"), Set.copyOf(asked));
        assertEquals(2, asked.size());
        assertEquals("2 von 5 Datenquellen liefern.", sources.summary().substring(0, 29));
    }

    @Test void twoChecksInARowWriteTheirLineOnce() {
        DataSources sources = sources(Map.of());
        List<String> lines = Collections.synchronizedList(new ArrayList<>());
        Logger log = Logger.getLogger("com.aresstack.aitrader.sources");
        Handler listening = new Handler() {
            @Override public void publish(LogRecord line) { lines.add(line.getMessage()); }
            @Override public void flush() { }
            @Override public void close() { }
        };
        log.addHandler(listening);
        try (SourceChecks checks = new SourceChecks(sources, clock)) {
            checks.run();
            checks.run();
            assertEquals(1, lines.size(), lines.toString());
            sources.failed("gdelt", "Teil", "weg", null, Duration.ZERO);
            checks.run();
            assertEquals(2, lines.size(), lines.toString());
        } finally {
            log.removeHandler(listening);
        }
    }

    @Test void theUsersOwnCheckAsksEverythingAndTellsOfEachAnswer() {
        DataSources sources = sources(Map.of("us-treasury", NOW, "marketaux", NOW.minus(Duration.ofHours(1))));
        List<String> through = Collections.synchronizedList(new ArrayList<>());
        SourceChecks.ask(sources, SourceChecks.all(sources, NOW), through::add);
        assertEquals(Set.of("informer", "gdelt", "marketaux", "us-treasury"), Set.copyOf(asked));
        // The one without its key is not asked; its row still learns that nothing more is coming.
        assertEquals(Set.of("informer", "gdelt", "marketaux", "us-treasury", "finnhub"), Set.copyOf(through));
        // Now it has just delivered one of its few answers of the day, so asking about all of them leaves it out.
        assertEquals(List.of("informer", "finnhub", "gdelt", "us-treasury"), SourceChecks.all(sources, NOW.plusSeconds(60)));
    }

    @Test void oneThatFailsIsStillReportedAsAnswered() {
        DataSources sources = sources(Map.of());
        sources.add(SourceCatalog.ECB, null, () -> {
            throw new IllegalStateException("weg");
        });
        List<String> through = Collections.synchronizedList(new ArrayList<>());
        SourceChecks.ask(sources, List.of("ecb", "gdelt"), through::add);
        assertEquals(Set.of("ecb", "gdelt"), Set.copyOf(through));
    }

    @Test void theLastDeliveriesSurviveARestartAndADamagedFile(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("news").resolve("sources.json");
        SourceHistory history = new SourceHistory(file);
        assertTrue(history.load().isEmpty());
        history.save(Map.of("gdelt", NOW));
        assertEquals(Map.of("gdelt", NOW), new SourceHistory(file).load());
        Files.writeString(file, "{\"schema\":1,\"delivered\":{\"gdelt\":\"gestern\",\"ecb\":\"2026-12-30T08:00:00Z\"}}");
        assertEquals(Map.of("ecb", NOW), history.load());
        Files.writeString(file, "kaputt");
        assertTrue(history.load().isEmpty());
        history.save(Map.of("ecb", NOW));
        assertEquals(1, history.load().size());
    }
}
