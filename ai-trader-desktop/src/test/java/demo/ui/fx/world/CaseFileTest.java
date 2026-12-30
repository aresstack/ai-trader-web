package demo.ui.fx.world;

import com.aresstack.aitrader.domain.world.CaseReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CaseFileTest {
    @TempDir Path folder;

    private static CaseReport report(String id, String headline) {
        return new CaseReport(id, Instant.parse("2026-12-01T10:15:30Z"), headline, "Demo Wire", "https://demo.invalid/" + id, "Broker, Demo",
                List.of("DEMO-A"), Set.of("US", "CN"));
    }

    @Test void reportsComeBackAsTheyWereKept() {
        List<CaseReport> reports = List.of(report("1", "Zölle auf „Halbleiter“"), new CaseReport("2", Instant.EPOCH, "Ohne alles", "", "", "", List.of(), Set.of()));
        new CaseFile(folder.resolve("world/events.json")).save(reports);

        assertEquals(reports, new CaseFile(folder.resolve("world/events.json")).load());
    }

    @Test void aDamagedLineCostsThatLineOnly() throws Exception {
        Path file = folder.resolve("events.json");
        new CaseFile(file).save(List.of(report("1", "Eins"), report("2", "Zwei")));
        Files.writeString(file, Files.readString(file).replaceFirst("2026-12-01T10:15:30Z", "gestern"));

        assertEquals(List.of("Zwei"), new CaseFile(file).load().stream().map(CaseReport::headline).toList());
    }

    @Test void nothingKeptIsNothingRead() {
        assertEquals(List.of(), new CaseFile(folder.resolve("missing.json")).load());
    }
}
