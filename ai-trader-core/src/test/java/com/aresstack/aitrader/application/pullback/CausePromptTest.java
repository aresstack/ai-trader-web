package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class CausePromptTest {
    private static final Instant NOON = Instant.parse("2026-03-10T12:00:00Z");
    private static final CauseReport CUT = report("a", "Halden Micro cuts 2026 revenue forecast to $1.8 billion");
    private static final CauseReport OFFICE = report("b", "Halden Micro loses its largest customer");
    private static final CauseFinding FOUND = CauseFinding.of(List.of(new PullbackCause(CauseKind.GUIDANCE, "", List.of(CUT), 0.9)), List.of(OFFICE), List.of(), NOON);

    private static CauseReport report(String id, String headline) {
        return CauseReport.at(id, headline, "Demo Wire", NOON, ZoneId.of("UTC"), "", "en", true);
    }

    @Test
    void takesOneSentenceAboutOneReport() {
        CauseFinding written = CausePrompt.read("1\nUmsatzprognose für 2026 auf 1,8 Mrd. Dollar gesenkt.", FOUND);

        assertEquals("Umsatzprognose für 2026 auf 1,8 Mrd. Dollar gesenkt", written.brief());
        assertEquals(CauseKind.GUIDANCE, written.causes().getFirst().kind());
    }

    @Test
    void mayChooseAReportTheRulesCouldNotRead() {
        CauseFinding written = CausePrompt.read("[2] Größter Kunde springt ab", FOUND);

        assertEquals("Größter Kunde springt ab", written.brief());
        assertEquals(CauseKind.REPORT, written.causes().getFirst().kind());
        assertEquals(OFFICE, written.causes().getFirst().reports().getFirst());
        assertEquals(List.of(), written.others());
    }

    @Test
    void aFigureThatStandsInNoReportIsThrownAway() {
        assertSame(FOUND, CausePrompt.read("1\nUmsatzprognose um 30 Prozent gesenkt", FOUND));
    }

    @Test
    void anAnswerThatPointsToNothingChangesNothing() {
        assertSame(FOUND, CausePrompt.read("0\nKein Beleg passt", FOUND));
        assertSame(FOUND, CausePrompt.read("7\nIrgendetwas anderes", FOUND));
        assertSame(FOUND, CausePrompt.read("Die Aktie fiel wegen der Prognose.", FOUND));
        assertSame(FOUND, CausePrompt.read("", FOUND));
        assertSame(FOUND, CausePrompt.read(null, FOUND));
        assertSame(FOUND, CausePrompt.read("1\n" + "sehr langer Satz ".repeat(20), FOUND));
    }
}
