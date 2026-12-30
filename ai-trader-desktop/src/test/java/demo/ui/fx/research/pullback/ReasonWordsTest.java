package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import org.junit.jupiter.api.Test;

import java.util.List;

import static demo.ui.fx.research.pullback.Falls.because;
import static demo.ui.fx.research.pullback.Falls.fall;
import static demo.ui.fx.research.pullback.Falls.report;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the reason of a fall stands in two short lines, without saying anything twice. */
class ReasonWordsTest {
    private final ReasonWords words = new ReasonWords(NewsInGerman.none());

    private void reads(String kind, String said, Pullback row) {
        assertEquals(kind, words.kind(row));
        assertEquals(said, words.said(row));
    }

    @Test void theKindStandsAboveAndTheReportBelowWithoutTheNameOfTheRow() {
        reads("Ausblick gesenkt", "Umsatz soll 2026 nur noch leicht steigen",
                fall("Halden Micro Inc.", -8, because(CauseKind.GUIDANCE, "", report("Halden Micro: Umsatz soll 2026 nur noch leicht steigen", "2026-03-16T07:30:00Z"))));
        reads("Analysten herabgestuft", "Musterbank rät nur noch zum Halten",
                fall("Halden Micro", -8, because(CauseKind.DOWNGRADE, "Musterbank rät nur noch zum Halten", report("Halden Micro downgraded by Musterbank", "2026-03-16T07:30:00Z"))));
    }

    @Test void marketAndSectorNameWhoFellToo() {
        reads("mit dem Gesamtmarkt gefallen", "Demo-US-Index", fall("Halden Micro", -2, because(CauseKind.MARKET, "")));
        reads("mit der Branche gefallen", "Halbleiter", fall("Halden Micro", -4, because(CauseKind.SECTOR, "")));
    }

    @Test void whatOnlyAHeadlineSaysOfTheSectorIsNotSaidAsAFact() {
        reads("Branche", "Chipwerte unter Druck",
                fall("Halden Micro", -4, because(CauseKind.SECTOR, "", report("Halden Micro: Chipwerte unter Druck", "2026-03-16T07:30:00Z"))));
        reads("mit der Branche gefallen", "Halbleiter",
                fall("Halden Micro", -4, because(CauseKind.SECTOR, "mit der Branche gefallen (Halbleiter)", report("Chipwerte unter Druck", "2026-03-16T07:30:00Z"))));
    }

    @Test void theKindIsNotSaidTwice() {
        PullbackCause named = because(CauseKind.SHORT_SELLER, "", report("Leerverkäufer greift Halden Micro an", "2026-03-16T07:30:00Z")).causes().getFirst();
        assertEquals("Leerverkäufer greift Halden Micro an", words.cause(named));
        PullbackCause unnamed = because(CauseKind.SHORT_SELLER, "", report("Schwere Vorwürfe gegen Halden Micro", "2026-03-16T07:30:00Z")).causes().getFirst();
        assertEquals("Leerverkäufer: Schwere Vorwürfe gegen Halden Micro", words.cause(unnamed));
        assertEquals("Lieferungen verzögern sich", words.cause(because(CauseKind.REPORT, "", report("Lieferungen verzögern sich", "2026-03-16T07:30:00Z")).causes().getFirst()));
    }

    @Test void aReportOfNoKnownKindSpeaksForItselfAndSaysWhoseItIs() {
        reads("Lieferungen verzögern sich um Monate", "Demo Wire, 16.03., 08:30 Uhr",
                fall("Halden Micro", -8, because(CauseKind.REPORT, "", report("Halden Micro: Lieferungen verzögern sich um Monate", "2026-03-16T07:30:00Z"))));
    }

    @Test void aDividendIsNoLoss() {
        Pullback row = fall("Cedar Foods", -1.1, CauseFinding.OPEN,
                new PriceAdjustment(PriceAdjustment.Kind.DIVIDEND, Falls.MONDAY, -1.0, "0,48 $ je Aktie", true), null);
        reads("Dividendenabschlag", "0,48 $ je Aktie, kein echter Verlust", row);
        assertTrue(ReasonWords.told(row));
    }

    @Test void whatIsNotKnownIsSaidAndStandsBack() {
        Pullback unknown = fall("Halden Micro", -8, Falls.nothing());
        reads("kein Grund gefunden", "", unknown);
        assertFalse(ReasonWords.told(unknown));
        CauseReport first = report("Halden Micro stellt auf einer Messe aus", "2026-03-16T07:30:00Z"), second = report("Halden Micro wird 40 Jahre alt", "2026-03-16T09:30:00Z");
        reads("kein Grund gefunden", "1 Meldung aus dieser Zeit", fall("Halden Micro", -8, CauseFinding.of(List.of(), List.of(first), List.of(), Falls.EVENING)));
        reads("kein Grund gefunden", "2 Meldungen aus dieser Zeit", fall("Halden Micro", -8, CauseFinding.of(List.of(), List.of(first, second), List.of(), Falls.EVENING)));
        reads("übliche Schwankung", "", fall("Brook Utilities", -0.6, CauseFinding.of(List.of(), List.of(first), List.of(), Falls.EVENING)));
        Pullback slight = fall("Brook Utilities", -0.6);
        reads("übliche Schwankung", "", slight);
        assertFalse(ReasonWords.told(slight));
        reads("wird gesucht …", "", fall("Halden Micro", -8, CauseFinding.OPEN.searching()));
    }

    @Test void onlyWholeWordsAreLeftOut() {
        assertEquals("senkt den Ausblick", ReasonWords.without("Demo Micro", "Demo Micro senkt den Ausblick"));
        assertEquals("Ausblick enttäuscht", ReasonWords.without("Demo Micro", "Demo Micro's Ausblick enttäuscht"));
        assertEquals("Ausblick gesenkt", ReasonWords.without("Demo Micro", "Demo Micro – Ausblick gesenkt"));
        assertEquals("Demo Microsystems meldet Zahlen", ReasonWords.without("Demo Micro", "Demo Microsystems meldet Zahlen"));
        assertEquals("Demo Micro-Chips werden knapp", ReasonWords.without("Demo Micro", "Demo Micro-Chips werden knapp"));
        assertEquals("Demo Micro", ReasonWords.without("Demo Micro", "Demo Micro"));
        assertEquals("Anderes", ReasonWords.without("", "Anderes"));
    }
}
