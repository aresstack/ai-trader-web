package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.ReportForecast.Published;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ReportDaysFileTest {
    private static final Instant READ = Instant.parse("2026-12-30T08:00:00Z");

    @TempDir Path home;

    @Test void whatTheDirectorySaidSurvivesTheEndOfTheProgram() {
        Path file = home.resolve("events").resolve("report-days.properties");
        Map<String, Published> companies = Map.of("DMU", new Published(READ, List.of(LocalDate.of(2026, 10, 29), LocalDate.of(2026, 7, 30))),
                "DMF.B", new Published(READ.plusSeconds(1), List.of()));
        new ReportDaysFile(file).save(companies);
        assertEquals(companies, new ReportDaysFile(file).load());
        assertFalse(Files.exists(file.resolveSibling("report-days.properties.tmp")));
    }

    @Test void aBrokenLineCostsNoOther() throws Exception {
        Path file = home.resolve("report-days.properties");
        assertEquals(Map.of(), new ReportDaysFile(file).load(), "there is none yet");
        Files.writeString(file, "DMU=2026-12-30T08:00:00Z 2026-10-29\nBAD=yesterday\nCUT=2026-12-30T08:00:00Z 2026-1\n\n");
        assertEquals(Map.of("DMU", new Published(READ, List.of(LocalDate.of(2026, 10, 29)))), new ReportDaysFile(file).load());
    }
}
