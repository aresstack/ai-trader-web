package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.Assessment;
import com.aresstack.aitrader.application.briefing.BriefingCard;
import com.aresstack.aitrader.application.briefing.BriefingLayout;
import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.SecurityNote;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BriefingFilesTest {
    private static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @TempDir Path folder;

    private BriefingFiles files() {
        return new BriefingFiles(folder, Runnable::run);
    }

    @Test void notesAreThereAfterARestart() {
        SecurityNotes notes = new SecurityNotes(files().notes(), CLOCK);
        notes.add("XX0000000001", "Demo Industrie AG", SecurityNote.USER, "Bei 90 noch einmal ansehen.");
        SecurityNote advisor = notes.add("xx0000000001", "Demo Industrie AG", "Analyst", "Bericht am Donnerstag.").orElseThrow();
        notes.change(advisor.id(), "Bericht am Freitag.");

        SecurityNotes again = new SecurityNotes(files().notes(), CLOCK);
        assertEquals(notes.of("XX0000000001"), again.of("XX0000000001"));
        assertEquals("Bericht am Freitag.", again.all().stream().filter(note -> !note.own()).findFirst().orElseThrow().text());

        again.delete(advisor.id());
        assertEquals(1, new SecurityNotes(files().notes(), CLOCK).all().size());
    }

    @Test void aDamagedFileDoesNotLoseTheNotesBefore() throws Exception {
        SecurityNotes notes = new SecurityNotes(files().notes(), CLOCK);
        notes.add("XX0000000001", "", SecurityNote.USER, "Erste");
        notes.add("XX0000000001", "", SecurityNote.USER, "Zweite");
        Files.writeString(folder.resolve("notes.json"), "{ kaputt");
        assertEquals(List.of("Erste"), new SecurityNotes(files().notes(), CLOCK).all().stream().map(SecurityNote::text).toList());
    }

    /** A disk that is slower than the user: only the newest state is written, and it is written last. */
    @Test void overtakenStatesAreNotWritten() {
        List<Runnable> later = new ArrayList<>();
        BriefingFiles slow = new BriefingFiles(folder, later::add);
        slow.save(new BriefingFiles.View(BriefingLayout.STANDARD.withShown(BriefingCard.NEWS, false), "YEAR"));
        slow.save(new BriefingFiles.View(BriefingLayout.STANDARD.withMoved(BriefingCard.NOTES, BriefingCard.REASON), "WEEK"));
        assertEquals(1, later.size());
        later.forEach(Runnable::run);

        BriefingFiles.View view = files().view();
        assertEquals("WEEK", view.period());
        assertTrue(view.layout().shows(BriefingCard.NEWS));
        assertTrue(view.layout().order().indexOf(BriefingCard.NOTES) < view.layout().order().indexOf(BriefingCard.REASON));
    }

    @Test void withoutAFileThePageIsAsItComes() {
        assertEquals(BriefingFiles.View.STANDARD, files().view());
        assertTrue(files().assessments().isEmpty());
        assertTrue(files().headlines().load("XX0000000001").isEmpty());
        assertTrue(new SecurityNotes(files().notes(), CLOCK).all().isEmpty());
    }

    @Test void keepsWhatAnAdvisorWrote() {
        Assessment written = Assessment.parse("+ Wächst seit Jahren. | Umsatz +8 % im Jahr\n- Viele Schulden. | 2,1 Jahresgewinne", "Analyst", NOW);
        assertFalse(written.isEmpty());
        files().saveAssessments(Map.of("XX0000000001", written));
        assertEquals(Map.of("XX0000000001", written), files().assessments());
    }

    @Test void keepsTheHeadlinesOfEachSecurityApart() {
        NewsRanking.Ranked one = new NewsRanking.Ranked("n1", NOW, "Demo Industrie hebt Prognose an", "Demo Ticker", "", true, NewsRanking.Topic.FORECAST, 9, 2);
        NewsRanking.Ranked other = new NewsRanking.Ranked("n2", NOW, "Demo US wins contract", "Demo Wire", "https://example.com/2", false, null, 3, 1);
        files().headlines().save("XX0000000001", List.of(one));
        files().headlines().save("id:DEMO/US 1", List.of(other));
        assertEquals(List.of(one), files().headlines().load("XX0000000001"));
        assertEquals(List.of(other), files().headlines().load("id:DEMO/US 1"));
    }
}
