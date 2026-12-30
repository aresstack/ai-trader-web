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

    @Test void onlyWhatIsUnknownIsAskedAndTheBrowserLast() {
        DataSources sources = sources(Map.of("us-treasury", NOW.minusSeconds(60), "gdelt", NOW.minus(Duration.ofHours(2)),
                "marketaux", NOW.minus(Duration.ofHours(2)), "informer", NOW.minus(Duration.ofDays(2))));
        try (SourceChecks checks = new SourceChecks(sources, clock)) {
            checks.run();
        }
        // Delivered a minute ago: known. Marketaux allows few requests, two hours ago is enough. The key is missing: not asked.
        assertEquals(List.of("gdelt", "informer"), asked);
        assertEquals("2 von 5 Datenquellen liefern.", sources.summary().substring(0, 29));
    }

    @Test void theUsersOwnCheckAsksEverythingThatCanAnswer() {
        DataSources sources = sources(Map.of("us-treasury", NOW, "marketaux", NOW));
        SourceChecks.all(sources);
        assertEquals(4, asked.size());
        assertEquals("informer", asked.get(3));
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
