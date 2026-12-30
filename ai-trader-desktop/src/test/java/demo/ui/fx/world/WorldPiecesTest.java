package demo.ui.fx.world;

import com.aresstack.aitrader.domain.world.CaseReport;
import demo.ui.fx.world.WorldLayout.Arrangement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

import static demo.ui.fx.world.WorldSample.NOW;
import static demo.ui.fx.world.WorldSample.ZONE;
import static org.junit.jupiter.api.Assertions.*;

/** Wording, arrangement and memory of the window; no toolkit needed. */
class WorldPiecesTest {
    // ── Wording ─────────────────────────────────────────────────

    @Test void timesReadAsAPersonSaysThem() {
        assertEquals("gerade eben", CaseText.ago(NOW.minusSeconds(60), NOW, ZONE));
        assertEquals("vor 20 Minuten", CaseText.ago(NOW.minusSeconds(20 * 60), NOW, ZONE));
        assertEquals("vor 1 Stunde", CaseText.ago(NOW.minusSeconds(110 * 60), NOW, ZONE));
        assertEquals("vor 5 Stunden", CaseText.ago(NOW.minusSeconds(5 * 3600), NOW, ZONE));
        assertEquals("gestern", CaseText.ago(Instant.parse("2026-12-28T07:00:00Z"), NOW, ZONE));
        assertEquals("vor 3 Tagen", CaseText.ago(Instant.parse("2026-12-26T12:00:00Z"), NOW, ZONE));
        assertEquals("am 5.12.", CaseText.ago(Instant.parse("2026-12-05T12:00:00Z"), NOW, ZONE));
        assertEquals("1 Meldung", CaseText.reports(1));
        assertEquals("4 Meldungen", CaseText.reports(4));
        assertEquals("", CaseText.percent(null));
    }

    private static CaseReport report(String id, String time, String headline) {
        return new CaseReport(id, time == null ? null : Instant.parse(time), headline, "Reuters", "", "Reuters", List.of(), Set.of());
    }

    @Test void reportsStandByDayAndInTheUsersLanguage() {
        List<CaseReport> reports = List.of(report("a", "2026-12-29T14:00:00Z", "Oil prices climb"), report("b", "2026-12-29T07:00:00Z", "Ölpreise steigen"),
                report("c", "2026-12-28T10:00:00Z", "Ölpreise fester"), report("d", null, "Ölmarkt im Blick"));
        UnaryOperator<String> german = headline -> headline.equals("Oil prices climb") ? "Ölpreise legen zu" : headline;

        List<String> lines = ReportsView.lines(reports, NOW, ZONE, german).stream().map(Object::toString).toList();
        assertEquals(List.of("Heute · 2 Meldungen", "15:00 · Ölpreise legen zu (Reuters)", "08:00 · Ölpreise steigen (Reuters)",
                "Gestern · 1 Meldung", "11:00 · Ölpreise fester (Reuters)", "Ohne Datum · 1 Meldung", "Ölmarkt im Blick (Reuters)"), lines);
        assertTrue(((ReportsView.Line.Item) ReportsView.lines(reports, NOW, ZONE, german).get(1)).translated());
    }

    // ── Arrangement ─────────────────────────────────────────────

    @Test void theWindowArrangesItselfByItsSize() {
        assertEquals(Arrangement.COLUMNS, WorldLayout.arrangement(1800, 950, true), "maximized on a big screen");
        assertEquals(Arrangement.GLOBE_ON_TOP, WorldLayout.arrangement(1115, 950, true), "between two side windows on a big screen");
        assertEquals(Arrangement.GLOBE_BELOW, WorldLayout.arrangement(740, 640, true), "on a small laptop");
        assertEquals(Arrangement.NO_GLOBE, WorldLayout.arrangement(1115, 950, false));
        assertEquals(Arrangement.SINGLE, WorldLayout.arrangement(400, 600, true), "a narrow column of its own");
        assertEquals(Arrangement.SINGLE, WorldLayout.arrangement(400, 600, false));
        assertEquals(Arrangement.ONE_AT_A_TIME, WorldLayout.arrangement(410, 290, true), "a small window with the globe");
        assertEquals(Arrangement.SINGLE, WorldLayout.arrangement(410, 290, false), "the globe is not wanted");
    }

    // ── Memory ──────────────────────────────────────────────────

    @Test void whatTheUserHasSetIsThereAfterARestart(@TempDir Path home) {
        Path file = home.resolve("world/view.json");
        WorldMemory memory = new WorldMemory(file, Runnable::run);
        assertEquals(WorldMemory.State.STANDARD, memory.state());
        memory.change(state -> state.withFilter(Set.of("Zölle", "Zinsen"), "Taiwan", "Halbleiter", WorldSubject.Kind.SHARE, "XX0000DEMOA9").withEvent("zoelle-chips"));
        memory.change(state -> state.withMap(GlobePane.Mode.EVENTS).withSince("week")
                .withLook(look -> look.withGlobe(false).withAlone(true).withList(true).withFolded(true).withTicker(false)));
        memory.change(state -> state.withBorders(new WorldLayout.Borders(280, 0.5, 0.35, 0.45)));

        WorldMemory.State read = new WorldMemory(file, Runnable::run).state();
        assertEquals(memory.state(), read);
        assertEquals(Set.of("Zölle", "Zinsen"), read.themes());
        assertEquals("Halbleiter", read.industry());
    }

    @Test void manyQuickChangesAreWrittenOnce(@TempDir Path home) {
        List<Runnable> waiting = new ArrayList<>();
        Path file = home.resolve("view.json");
        WorldMemory memory = new WorldMemory(file, waiting::add);
        for (int step = 0; step < 50; step++) {
            double width = 250 + step;
            memory.change(state -> state.withBorders(new WorldLayout.Borders(width, 0.4, 0.4, 0.4)));
        }
        assertEquals(1, waiting.size());
        waiting.get(0).run();
        assertEquals(299, new WorldMemory(file, Runnable::run).state().borders().list());
        memory.change(state -> state.withBorders(new WorldLayout.Borders(299, 0.4, 0.4, 0.4)));
        assertEquals(1, waiting.size(), "nothing new is not written");
    }

    @Test void aDamagedFileOrAStrangeSizeCostsOnlyTheMemory(@TempDir Path home) throws Exception {
        Path file = home.resolve("view.json");
        Files.writeString(file, "{ not json");
        assertEquals(WorldMemory.State.STANDARD, new WorldMemory(file, Runnable::run).state());

        Path other = home.resolve("other.json");
        WorldMemory memory = new WorldMemory(other, Runnable::run);
        memory.change(state -> state.withBorders(new WorldLayout.Borders(9000, 5, -1, 0.4)).withEvent("x"));
        WorldMemory.State read = new WorldMemory(other, Runnable::run).state();
        assertEquals("x", read.event());
        assertEquals(WorldLayout.Borders.STANDARD.list(), read.borders().list());
        assertEquals(WorldLayout.Borders.STANDARD.top(), read.borders().top());
    }
}
