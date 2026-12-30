package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.CauseCandidate;
import com.aresstack.aitrader.application.pullback.CauseResearch;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class PullbackFilesTest {
    private static final LocalDate DAY = LocalDate.of(2026, 3, 16);
    private static final Instant NOW = Instant.parse("2026-03-16T21:00:00Z");

    @TempDir Path folder;

    @Test void howTheWindowWasLeftIsFoundAgain() {
        PullbackFiles files = new PullbackFiles(folder);
        assertEquals(PullbackFiles.Choices.STANDARD, files.choices());
        PullbackFiles.Choices chosen = files.choices().with(PullbackUniverse.of("dax")).with(PullbackSpan.WEEK).withSmallest(5).withDismissed(true).withBeside(0.4).withAbove(0.3).reviewed(java.time.LocalDate.of(2026, 3, 2));
        files.save(chosen);
        assertEquals(chosen, new PullbackFiles(folder).choices());
        assertEquals("dax", new PullbackFiles(folder).choices().universe().orElseThrow().id());
        files.save(chosen.with(Optional.<PullbackUniverse>empty()));
        assertTrue(new PullbackFiles(folder).choices().universe().isEmpty(), "back to the time of day");
    }

    @Test void marksAndReportsSurviveARestart() {
        PullbackFiles files = new PullbackFiles(folder);
        PullbackMark mark = new PullbackMark(PullbackMark.Kind.WATCHED, "XX0DEMO00017", "Halden Micro", "ID", new Listing(new ListingId("L"), "ID", "NYSE", "Demo NYSE", "USD", BigDecimal.ONE), "us",
                DAY, PullbackSpan.WEEK, -8.4, 91.6, DAY, NOW, "Prognose gesenkt", "abwarten: fällt noch");
        files.saveMarks(List.of(mark));
        assertEquals(List.of(mark), new PullbackFiles(folder).marks());

        CauseResearch research = new CauseResearch(List.of(
                CauseCandidate.headline(CauseReport.at("r1", "Halden Micro cuts outlook", "Demo Wire", NOW, ZoneId.of("Europe/Berlin"), "https://example.org/r1", "en", true)),
                new CauseCandidate(new CauseReport("e1", "Quartalszahlen", "Demo", DAY, null, MarketPhase.AFTER_CLOSE, "", "de", true), CauseKind.EARNINGS, "Gewinn unter den Erwartungen")),
                List.of(), "rechnet mit weniger Umsatz", "r1", true, NOW);
        files.saveResearch("XX0DEMO00017", DAY, research);
        CauseResearch read = new PullbackFiles(folder).research("xx0demo00017", DAY).orElseThrow();
        assertEquals(research.candidates(), read.candidates());
        assertEquals("rechnet mit weniger Umsatz", read.written());
        assertTrue(read.thorough());
        assertTrue(files.research("XX0DEMO00017", DAY.minusDays(1)).isEmpty(), "another fall of the same stock");
    }

    @Test void oldReportsAreForgottenAndWhatCannotBeReadCountsAsNotThere() throws Exception {
        PullbackFiles files = new PullbackFiles(folder);
        CauseResearch nothing = new CauseResearch(List.of(), List.of(), "", "", false, NOW);
        files.saveResearch("XX0DEMO00017", DAY, nothing);
        files.saveResearch("XX0DEMO00025", DAY.minusDays(200), nothing);
        Path reasons = folder.resolve("reasons");
        try (Stream<Path> all = Files.list(reasons)) {
            Path old = all.filter(file -> file.getFileName().toString().startsWith("XX0DEMO00025")).findFirst().orElseThrow();
            Files.setLastModifiedTime(old, FileTime.from(NOW.minus(Duration.ofDays(200))));
        }
        files.forgetOld(Instant.now());
        assertTrue(files.research("XX0DEMO00025", DAY.minusDays(200)).isEmpty());
        assertTrue(files.research("XX0DEMO00017", DAY).isPresent());

        Files.writeString(folder.resolve("window.json"), "{ not json");
        assertEquals(PullbackFiles.Choices.STANDARD, new PullbackFiles(folder).choices());
        assertEquals(List.of(), new PullbackFiles(folder.resolve("elsewhere")).marks());
    }
}
