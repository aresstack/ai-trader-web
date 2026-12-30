package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A report as it is read aloud: who says what, and where the voice is. */
class ReportScriptTest {
    private final ReportScript script = ReportScript.of(Samples.morning());

    @Test void everyAdvisorReadsTheirOwnPart() {
        assertEquals(List.of("Guten Morgen, das ist dein Bericht für Dienstag, den dritten März.", "Marktlage.", "Der S und P 500 hat gestern 0,6 Prozent verloren.",
                "Der DAX hat 0,3 Prozent gewonnen.", "Meine Werte.", "Demo Industrie hat gestern 4,2 Prozent verloren.", "Meldung dazu: Demo Industrie senkt die Prognose.",
                "Dein Call auf Demo Industrie läuft noch 45 Tage.", "Worauf ich heute achten würde.", "Auf Demo Industrie, denn der Kurs steht nahe am Jahrestief."),
                script.lines().stream().map(ReportScript.Line::spoken).toList());
        String trade = voice("handel"), research = voice("forschung");
        assertEquals(List.of(trade, trade, trade, trade, research, research, research, research, trade, trade), script.lines().stream().map(ReportScript.Line::voice).toList());
        // The first voice opens the report and goes on without a break; then every part is one stretch.
        assertEquals(List.of(4, 8, 10), List.of(script.sameVoice(0), script.sameVoice(4), script.sameVoice(8)));
        assertEquals(1, script.minutes());
    }

    @Test void aStepForwardLeadsToTheNextPart() {
        assertEquals(4, script.nextPart(0), "from the opening line the first part is no step at all");
        assertEquals(4, script.nextPart(2));
        assertEquals(8, script.nextPart(4));
        assertEquals(script.lines().size(), script.nextPart(8));
        assertEquals(6, script.line(DailySection.MINE, 1));
        assertEquals(4, script.line(DailySection.MINE, -1));
        assertEquals(0, script.line(DailySection.WORLD, 0), "a part the report does not have");
    }

    @Test void whatSoundsIsFoundInTheReport() {
        assertEquals(5, script.spokenIn("Demo Industrie hat gestern 4,2 Prozent verloren.", 4, 8));
        // A voice that takes a breath at the colon says one line in two pieces.
        assertEquals(6, script.spokenIn("Meldung dazu:", 5, 8));
        assertEquals(6, script.spokenIn("Demo Industrie senkt die Prognose.", 6, 8));
        assertEquals(-1, script.spokenIn("Etwas anderes.", 4, 8));
        assertEquals(-1, script.spokenIn(" ", 4, 8));
    }

    @Test void aSentenceKnowsWhichWindowShowsWhatItIsAbout() {
        assertEquals(List.of("W1"), script.lines().get(5).shown().stream().map(DailyFact::id).toList());
        assertEquals(List.of("W2"), script.lines().get(7).shown().stream().map(DailyFact::id).toList());
        assertTrue(script.lines().get(2).shown().isEmpty(), "nothing in the program shows more of it");
    }

    static String voice(String advisor) {
        return Advisor.staff().stream().filter(each -> each.id().equals(advisor)).findFirst().orElseThrow().voice();
    }
}
