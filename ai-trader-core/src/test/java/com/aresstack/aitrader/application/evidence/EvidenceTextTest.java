package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.PastCase;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceTextTest {
    private static EvidenceReport report(Expectation expectation, double costs, Outcome... outcomes) {
        return new EvidenceReport(new EvidenceSubject("pattern/demo", EvidenceFamily.CANDLE_PATTERN, "Demo-Muster", expectation, ""),
                new Situation(Situation.Market.US, Situation.Trend.UP, Situation.Phase.ANY), 1512, LocalDate.of(2017, 3, 1),
                LocalDate.of(2023, 9, 1), LocalDate.of(2026, 12, 29), costs, List.of(outcomes));
    }

    private static Outcome outcome(int days, int cases, double mean, double higher, double usualMean, double usualHigher, Verdict verdict) {
        return new Outcome(days, cases, cases, mean, mean, higher, usualMean, usualHigher, -1, 1, 0, cases / 3, 0, verdict);
    }

    @Test
    void theSentenceAlwaysNamesCasesAndTheUsualFigures() {
        EvidenceReport report = report(Expectation.HIGHER, 0.7, outcome(10, 214, 1.1, 54.2, 0.6, 51.9, Verdict.NO_DIFFERENCE));
        assertEquals("In 214 Fällen nach zehn Handelstagen im Mittel +1,1 % (sonst +0,6 %), in 54 % höher (sonst 52 %). Kein messbarer Vorteil.",
                EvidenceText.sentence(report));
        assertEquals("Nach 10 Tagen in 54 % höher (sonst 52 %), 214 Fälle", EvidenceText.brief(report));
        assertEquals("US-Aktien im Aufwärtstrend, 1.512 Werte, 03/2017 bis 12/2026", EvidenceText.basis(report));
        EvidenceReport german = new EvidenceReport(report.subject(), new Situation(Situation.Market.GERMANY, Situation.Trend.DOWN, Situation.Phase.ANY), 1,
                report.from(), report.checkFrom(), report.to(), report.costs(), report.outcomes());
        assertEquals("deutsche Aktien im Abwärtstrend, 1 Wert, 03/2017 bis 12/2026", EvidenceText.basis(german));
        assertEquals("Deutsche Aktien im Abwärtstrend, 1 Wert, 03/2017 bis 12/2026", EvidenceText.basisLine(german), "as a line of its own");
    }

    @Test
    void aBearishSignalIsJudgedByFallingPrices() {
        EvidenceReport report = report(Expectation.LOWER, 0.7, outcome(1, 1214, -0.2, 46, 0.04, 52, Verdict.WORSE));
        assertEquals("In 1.214 Fällen nach einem Handelstag im Mittel −0,2 % (sonst 0,0 %), in 54 % tiefer (sonst 48 %). "
                + "Der Kurs lief danach messbar schlechter als üblich.", EvidenceText.sentence(report));
        assertEquals("Nach 1 Tag in 54 % tiefer (sonst 48 %), 1.214 Fälle", EvidenceText.brief(report));
        assertTrue(EvidenceText.keptItsWord(report, report.headline()));
    }

    @Test
    void atTheMouseOneShortLineIsEnough() {
        assertEquals("Trefferquote 54% (sonst 52%)",
                EvidenceText.hitRate(report(Expectation.HIGHER, 0.7, outcome(10, 214, 1.1, 54.2, 0.6, 51.9, Verdict.NO_DIFFERENCE))));
        assertEquals("Trefferquote 46% (sonst 48%)",
                EvidenceText.hitRate(report(Expectation.LOWER, 0.7, outcome(10, 214, 0.9, 54.2, 0.6, 51.9, Verdict.NO_DIFFERENCE))), "a warning is right when the price falls");
        assertEquals("", EvidenceText.hitRate(report(Expectation.HIGHER, 0.7, outcome(10, 12, 4.8, 83, 0.6, 52, Verdict.TOO_FEW))));
        assertEquals("", EvidenceText.hitRate(report(Expectation.OPEN, 0.7, outcome(10, 214, 1.1, 54.2, 0.6, 51.9, Verdict.NO_DIFFERENCE))), "it foretells nothing");
    }

    @Test
    void anAdvantageSmallerThanTheCostsIsSaidSo() {
        Outcome small = outcome(20, 900, 1.3, 56, 0.9, 54, Verdict.BETTER);
        EvidenceReport report = report(Expectation.HIGHER, 0.7, small);
        assertTrue(EvidenceText.sentence(report, small).endsWith("Messbarer Vorteil, aber kleiner als die Kosten von Kauf und Verkauf."));
        assertEquals("Kaum. Nach 20 Handelstagen waren es im Mittel +1,3 %. Andere Aktien in gleicher Trendlage brachten an denselben Tagen +0,9 %. "
                + "Der Unterschied ist kleiner als die Kosten von 0,7 %.", EvidenceText.buyAnswer(report, small));
        Outcome large = outcome(20, 900, 2.4, 60, 0.9, 54, Verdict.BETTER);
        assertEquals("In der Vergangenheit ja. Nach 20 Handelstagen waren es im Mittel +2,4 %, nach Kosten +1,7 %. "
                + "Andere Aktien in gleicher Trendlage brachten an denselben Tagen +0,9 %.", EvidenceText.buyAnswer(report(Expectation.HIGHER, 0.7, large), large));
    }

    @Test
    void aDifferenceThatShowsOnlyLaterIsNamedToo() {
        EvidenceReport report = report(Expectation.HIGHER, 0.7, outcome(5, 640, 0.6, 61, 0.4, 60, Verdict.NO_DIFFERENCE),
                outcome(10, 640, 1.0, 59, 0.5, 55, Verdict.NO_DIFFERENCE), outcome(20, 630, 2.7, 62, 1.0, 52, Verdict.BETTER));
        assertEquals("Nicht wegen dieses Signals: Nach zehn Handelstagen waren es im Mittel +1,0 %. Andere Aktien in gleicher Trendlage brachten "
                + "an denselben Tagen +0,5 %. Der Unterschied kann Zufall sein. Nach 20 Handelstagen war der Unterschied messbar: +2,7 % statt +1,0 %.",
                EvidenceText.buyAnswer(report));
    }

    @Test
    void whatAWarrantHadMadeOfItIsSaidInWholePercent() {
        Outcome share = outcome(10, 214, 1.1, 54.2, 0.6, 51.9, Verdict.NO_DIFFERENCE);
        Outcome both = share.with(new WarrantOutcome(200, 3.4, 44.4, -0.3, 40.8));
        EvidenceReport report = report(Expectation.HIGHER, 0.7, both);
        assertEquals("Mit einem Optionsschein im Mittel +3 % (sonst 0 %), in 44 % mit Gewinn (sonst 41 %).", EvidenceText.warrant(report, both));
        assertEquals("", EvidenceText.warrant(report, share), "not reckoned");
        assertEquals("", EvidenceText.warrant(report, share.with(new WarrantOutcome(29, 3.4, 44, 1, 41))), "too few with prices old enough");
        assertEquals("", EvidenceText.warrant(report, outcome(10, 214, 1, 54, 1, 52, Verdict.TOO_FEW).with(new WarrantOutcome(200, 3, 44, 1, 41))));
        EvidenceReport warning = report(Expectation.LOWER, 0.7, both);
        assertTrue(EvidenceText.warrant(warning, both).startsWith("Mit einem Optionsschein auf steigende Kurse im Mittel +3 %"), "nobody takes it for a put");
        assertTrue(EvidenceText.buyAnswer(warning).contains("Mit einem Optionsschein auf steigende Kurse waren es nach zehn Handelstagen im Mittel +3 %"),
                EvidenceText.buyAnswer(warning));
        assertTrue(EvidenceText.row(report, both).endsWith("| kein messbarer Unterschied | mit Optionsschein im Mittel +3 %, sonst 0 %, Gewinn in 44 %, sonst 41 %"),
                EvidenceText.row(report, both));
        assertTrue(EvidenceText.buyAnswer(report).endsWith("Der Unterschied kann Zufall sein. Mit einem Optionsschein waren es nach zehn Handelstagen im Mittel "
                + "+3 %, 44 % der Käufe endeten mit Gewinn, sonst 41 %."), EvidenceText.buyAnswer(report));
        assertTrue(EvidenceText.WARRANT.contains("noch mindestens 3 Monate läuft") && EvidenceText.WARRANT.contains("15 % mehr Schwankung") && EvidenceText.WARRANT.contains("Die Spanne von 1,5 % ist abgezogen"), EvidenceText.WARRANT);
    }

    @Test
    void anAdvantageThatATimeValueEatsUpIsSaidSo() {
        Outcome outcome = outcome(10, 900, 0.9, 55, 0.2, 51, Verdict.BETTER).with(new WarrantOutcome(880, -1.2, 41, -4, 38));
        assertTrue(EvidenceText.buyAnswer(report(Expectation.HIGHER, 0.7, outcome))
                .endsWith(" Für einen Optionsschein reichte das nicht: im Mittel −1 %, 41 % der Käufe endeten mit Gewinn, sonst 38 %."));
    }

    @Test
    void tooFewCasesGiveNoFigureThatCouldBeMistakenForAResult() {
        EvidenceReport few = report(Expectation.HIGHER, 0.7, outcome(10, 12, 4.8, 83, 0.6, 52, Verdict.TOO_FEW));
        assertEquals("Bisher nur 12 Fälle, das sind zu wenige für eine Aussage.", EvidenceText.sentence(few));
        assertEquals("Erst 12 Fälle, zu wenige für eine Aussage", EvidenceText.brief(few));
        assertFalse(EvidenceText.buyAnswer(few, few.headline()).contains("%"));
        EvidenceReport crowded = report(Expectation.HIGHER, 0.7, outcome(60, 85, 4.8, 83, 0.6, 52, Verdict.TOO_FEW));
        assertEquals("Es gibt 85 Fälle, aber sie stammen aus zu wenigen verschiedenen Zeiträumen für eine Aussage.", EvidenceText.sentence(crowded));
        EvidenceReport none = report(Expectation.HIGHER, 0.7, outcome(10, 0, 0, 0, 0.6, 52, Verdict.TOO_FEW));
        assertEquals("Noch kein Fall gemessen", EvidenceText.brief(none));
    }

    @Test
    void theFewCasesOfAShareAreCountedAndNeverGivenAsARate() {
        assertEquals("Nach 10 Tagen stand der Kurs in 9 von 14 Fällen höher, üblich wären 7.", EvidenceText.counted(new PastCases(10, 14, 9, 5, 52, 47, List.of()), Expectation.HIGHER));
        assertEquals("Nach 1 Tag stand der Kurs in 5 von 14 Fällen tiefer, üblich wären 7.", EvidenceText.counted(new PastCases(1, 14, 9, 5, 52, 47, List.of()), Expectation.LOWER));
        assertEquals("Nach 10 Tagen stand der Kurs in keinem von 3 Fällen höher.", EvidenceText.counted(new PastCases(10, 3, 0, 3, 52, 47, List.of()), Expectation.HIGHER));
        assertEquals("Nach 10 Tagen stand der Kurs höher.", EvidenceText.counted(new PastCases(10, 1, 1, 0, 52, 47, List.of()), Expectation.OPEN));
        assertEquals("Nach 10 Tagen stand der Kurs nicht tiefer.", EvidenceText.counted(new PastCases(10, 1, 1, 0, 52, 47, List.of()), Expectation.LOWER));
        assertEquals("Nach 10 Tagen stand der Kurs in 9 von 14 Fällen höher.",
                EvidenceText.counted(new PastCases(10, 14, 9, 5, Double.NaN, Double.NaN, List.of()), Expectation.HIGHER), "what is usual is not known for all shares together");
        assertEquals("", EvidenceText.counted(PastCases.none(10), Expectation.HIGHER));
    }

    @Test
    void aSingleCaseSaysHowFarItHasCome() {
        assertEquals("Zum ersten Kurs am Tag danach gekauft, nach zehn Handelstagen +4,2 %.", EvidenceText.told(oneCase(10, 4.21), 10));
        assertEquals("Zum ersten Kurs am Tag danach gekauft, nach einem Handelstag 0,0 %.", EvidenceText.told(oneCase(1, 0.0), 1));
        assertEquals("Zum ersten Kurs am Tag danach gekauft, nach vier von zehn Handelstagen −1,3 %.", EvidenceText.told(oneCase(4, -1.26), 10));
        assertEquals("Zum ersten Kurs am Tag danach gekauft, nach 35 von 60 Handelstagen −1,3 %.", EvidenceText.told(oneCase(35, -1.26), 60));
        assertEquals("Das Signal ist vom neuesten Handelstag, danach gab es noch keinen Kurs.", EvidenceText.told(oneCase(0, null), 10));
    }

    private static PastCase oneCase(int passed, Double move) {
        return new PastCase("DEMO1", "Beispiel Eins", Situation.Market.US, LocalDate.of(2026, 12, 29), passed, move, null, List.of(10.0), 0);
    }

    @Test
    void aSignalThatDidTheOppositeIsNamedAsMisleading() {
        EvidenceReport warning = report(Expectation.LOWER, 0.7, outcome(10, 500, 1.4, 58, 0.5, 52, Verdict.BETTER));
        assertTrue(EvidenceText.sentence(warning).endsWith("Der Kurs lief danach sogar messbar besser als üblich, die Warnung führte in die Irre."));
        assertFalse(EvidenceText.keptItsWord(warning, warning.headline()));
        EvidenceReport promise = report(Expectation.HIGHER, 0.7, outcome(10, 500, -0.4, 47, 0.5, 52, Verdict.WORSE));
        assertTrue(EvidenceText.sentence(promise).endsWith("das Signal führte in die Irre."));
        assertTrue(EvidenceText.buyAnswer(promise, promise.headline()).startsWith("Nein."));
    }
}
