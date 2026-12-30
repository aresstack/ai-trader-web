package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdeaTextTest {
    private static final LocalDate FROM = LocalDate.of(2019, 3, 4), TO = LocalDate.of(2026, 2, 27);

    private static TrackRecord record(int cases, double mean, double error, Double usual) {
        return new TrackRecord(cases, cases * 2 / 5, cases / 2, mean, error, usual, 0, 38, FROM, TO, "Rücksetzer im Aufwärtstrend");
    }

    @Test void aMeasurementIsStatedWithItsCasesAndItsYardstick() {
        TrackRecord good = record(214, 1.42, 0.3, 0.31);
        assertEquals("50 % von 214 Fällen mit Gewinn, im Mittel +1,4 %", IdeaText.brief(good));
        assertEquals("Dieselbe Regel schlug von 03/2019 bis 02/2026 bei 38 Werten 214-mal an. 40 % erreichten das Ziel vor dem Stopp, 50 % endeten mit Gewinn. "
                + "Im Mittel blieben nach Kosten +1,4 % je Fall, ein Kauf derselben Werte an einem beliebigen Tag brachte +0,3 %. Das ist ein messbarer Vorteil.",
                IdeaText.sentence(good));
    }

    @Test void aMeasurementAlsoSaysWhatAWarrantMadeOfIt() {
        TrackRecord share = record(214, 1.42, 0.3, 0.31);
        assertEquals("", IdeaText.warrant(share), "measured before warrants were reckoned");
        TrackRecord both = new TrackRecord(214, 90, 110, 1.42, 0.3, 0.31, 0, 38, FROM, TO, "Rücksetzer", new WarrantOutcome(210, -3.6, 41.4, -5.2, 38.7));
        assertEquals("Mit einem Optionsschein im Mittel −4 % (sonst −5 %), in 41 % mit Gewinn (sonst 39 %).", IdeaText.warrant(both));
        assertEquals("", IdeaText.warrant(new TrackRecord(214, 90, 110, 1.42, 0.3, 0.31, 0, 38, FROM, TO, "Rücksetzer", new WarrantOutcome(12, 8, 60, 1, 40))), "too few");
        assertEquals("", IdeaText.warrant(null));
    }

    @Test void tooFewCasesGetNoRate() {
        assertEquals("Erst 9 Fälle", IdeaText.brief(record(9, 5, 1, 0.0)));
        assertEquals("Dieselbe Regel kam bisher 9-mal vor, das ist zu wenig für eine Quote.", IdeaText.sentence(record(9, 5, 1, 0.0)));
        assertEquals("Nicht gemessen", IdeaText.brief(null));
    }

    @Test void theVerdictDoesNotPromiseWhatChanceExplains() {
        assertEquals("Der Unterschied ist nicht größer als der Zufall.", IdeaText.verdict(record(80, 1.0, 0.6, 0.2)));
        assertEquals("Besser als üblich, aber nach Kosten blieb nichts übrig.", IdeaText.verdict(record(80, -0.2, 0.1, -0.9)));
        assertEquals("Ein Vorteil ist nicht messbar.", IdeaText.verdict(record(80, 0.1, 0.4, 0.3)));
        assertEquals("Das war messbar schlechter als üblich.", IdeaText.verdict(record(300, -1.0, 0.2, 0.4)));
        assertTrue(record(80, 1.0, 0.3, 0.2).proven());
        assertFalse(record(80, 1.0, 0.5, 0.2).proven());
    }

    @Test void figuresAreWrittenTheGermanWay() {
        assertEquals("1.234,50 $", IdeaText.price(1234.5, "USD"));
        assertEquals("0,0421 €", IdeaText.price(0.0421, "EUR"));
        assertEquals("0,598 €", IdeaText.price(0.598, "EUR"), "as warrants are quoted");
        assertEquals("−1,3 %", IdeaText.percent(-1.26));
        assertEquals("0,0 %", IdeaText.percent(-0.04));
        assertEquals("210 Mio. $", IdeaText.amount(209_800_000, "USD"));
        assertEquals("Risiko 5,0 %, Chance 12,0 %", IdeaText.odds(PriceLevels.of(100, 95, 112)));
        assertEquals("2,4-mal das Risiko", IdeaText.ratio(PriceLevels.of(100, 95, 112)));
        assertEquals("übermorgen", IdeaText.ahead(TO.plusDays(2), TO));
        assertEquals("am 3. April", IdeaText.ahead(LocalDate.of(2026, 4, 3), TO));
        assertEquals("1 Idee", IdeaText.count(1, "Idee", "Ideen"));
        assertEquals("1.200 Ideen", IdeaText.count(1200, "Idee", "Ideen"));
    }

    @Test void whatBecameOfAnIdeaIsSaidWithItsTime() {
        assertEquals("Ziel erreicht nach 14 Handelstagen", IdeaText.ended(outcome(IdeaOutcome.State.TARGET, 14)));
        assertEquals("Stopp erreicht nach einem Handelstag", IdeaText.ended(outcome(IdeaOutcome.State.STOP, 1)));
        assertEquals("Läuft seit 5 Handelstagen", IdeaText.ended(outcome(IdeaOutcome.State.OPEN, 5)));
        assertEquals("Gerade erst vorgeschlagen", IdeaText.ended(outcome(IdeaOutcome.State.OPEN, 0)));
    }

    private static IdeaOutcome outcome(IdeaOutcome.State state, int sessions) {
        return new IdeaOutcome(state, TO, IdeaFixtures.d(100), 0, -0.5, null, sessions);
    }
}
