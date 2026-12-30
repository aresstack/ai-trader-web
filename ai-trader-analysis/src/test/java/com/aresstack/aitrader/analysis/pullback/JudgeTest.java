package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackFacts;
import com.aresstack.aitrader.domain.pullback.PullbackParts;
import com.aresstack.aitrader.domain.pullback.PullbackPoint;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;
import com.aresstack.aitrader.domain.pullback.PullbackTrend.Turn;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict.Stance;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import com.aresstack.aitrader.domain.pullback.SimilarCases.Outcome;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JudgeTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 16);
    private static final PullbackDrop DROP = new PullbackDrop(-8, 92, null, 100, TODAY.minusDays(3), TODAY, TODAY, -8);

    private PullbackDrop drop = DROP;
    private Turn turn = Turn.STEADYING;
    private Double average = 80.0;
    private Double support;
    private PriceAdjustment adjustment;
    private CauseKind cause;
    private double edge;
    private PullbackFacts company = PullbackFacts.NONE;

    private Judge.Facts facts() {
        PullbackTrend trend = new PullbackTrend(turn, 90, TODAY, 0, 96, average, 85.0, support, support == null ? 0 : 3, 2, null);
        SimilarCases cases = new SimilarCases(120, 40, TODAY.minusYears(9), TODAY.minusYears(1), "", List.of(new Outcome(20, 118, 0.55 + edge / 40, 1 + edge, 1, -30, 1, 0.55)));
        CauseFinding finding = cause == null ? CauseFinding.OPEN : CauseFinding.of(List.of(new PullbackCause(cause, "",
                List.of(CauseReport.at("1", "Demo", "Demo-Ticker", Instant.parse("2026-03-16T12:00:00Z"), java.time.ZoneOffset.UTC, "", "de", true)), 0.9)), List.of(), List.of(), Instant.EPOCH);
        return new Judge.Facts(PullbackSpan.TODAY, drop, "USD", new PullbackParts(-8, -1, "S&P 500", -1.0, "Software", -6, 1.2), adjustment, trend, null, cases, finding, company, TODAY);
    }

    private PullbackVerdict verdict() {
        return Judge.verdict(facts());
    }

    @Test void aSteadyPriceInAnUpwardTrendIsWorthALook() {
        assertEquals("einen Blick wert: fängt sich, Aufwärtstrend hält", verdict().text());
        turn = Turn.TURNED;
        average = 100.0;
        support = 89.0;
        assertEquals("einen Blick wert: hat gedreht an einer Unterstützung", verdict().text());
    }

    @Test void whatStillFallsWaits() {
        turn = Turn.FALLING;
        assertEquals("abwarten: fällt noch", verdict().text());
        edge = 2;
        assertEquals(Stance.LOOK, verdict().stance(), "unless such falls were usually made up in this trend");
    }

    @Test void aLastingReasonOrAFallingKnifeKeepsOneAway() {
        turn = Turn.FALLING;
        average = 100.0;
        assertEquals("abwarten: fällt noch, unter dem 200-Tage-Schnitt", verdict().text());
        cause = CauseKind.GUIDANCE;
        assertEquals("Finger weg: Ausblick gesenkt, fällt noch und liegt unter dem 200-Tage-Schnitt", verdict().text());
        cause = null;
        average = 130.0;
        assertEquals("Finger weg: fallendes Messer, 29 % unter dem 200-Tage-Schnitt", verdict().text());
        turn = Turn.STEADYING;
        edge = -4;
        assertEquals("Finger weg: ähnliche Fälle liefen danach schlechter als üblich", verdict().text());
    }

    @Test void whereShareholdersMayLoseEverythingNoChartHelps() {
        turn = Turn.TURNED;
        edge = 3;
        cause = CauseKind.INSOLVENCY;
        assertEquals("Finger weg: Insolvenz oder Geldnot, für Aktionäre bleibt oft nichts übrig", verdict().text());
        cause = CauseKind.ACCOUNTS;
        assertEquals("Finger weg: Zweifel an der Bilanz, auf die Zahlen ist gerade kein Verlass", verdict().text());
        cause = CauseKind.ORDER_LOST;
        assertEquals("abwarten: Auftrag oder Kunde verloren, das wirkt länger nach", verdict().text());
        cause = CauseKind.INDEX_EXIT;
        assertEquals(Stance.LOOK, verdict().stance(), "nothing happened to the business");
    }

    /** Every kind of reason that has something to keep in mind, with its weight and the headline's source. */
    @Test void theReasonSaysWhatToKeepInMind() {
        List<String> said = new ArrayList<>();
        for (CauseKind kind : CauseKind.values()) {
            cause = kind;
            Judge.points(facts()).stream().filter(point -> point.basis().equals("Demo-Ticker")).forEach(point -> said.add((point.speaksFor() ? "+" : "-") + point.weight() + " " + point.text()));
        }
        assertEquals(List.of(
                "-3 Ausblick gesenkt: Die Firma selbst rechnet mit weniger",
                "-3 Insolvenz oder Geldnot: Für Aktionäre bleibt dabei oft nichts übrig",
                "-3 Zweifel an der Bilanz: Auf die Zahlen der Firma ist gerade kein Verlass",
                "-2 Leerverkäufer verdienen an fallenden Kursen, ob ihre Vorwürfe stimmen, ist offen",
                "-3 Rückschlag bei Medikament: Einnahmen, mit denen viele rechneten, kommen später oder nie",
                "-3 Auftrag oder Kunde verloren: Dieser Umsatz fehlt auch in den nächsten Quartalen",
                "-3 Dividende gekürzt: Die Firma braucht das Geld selbst",
                "+1 Abschreibung: Sie senkt den Gewinn einmal, Geld fließt dabei nicht ab",
                "-3 Recht und Behörden: Ausgang und Kosten sind offen",
                "-3 Kapitalerhöhung: Der Gewinn verteilt sich auf mehr Aktien",
                "-1 Zukauf: Er kostet erst einmal Geld, ob er sich lohnt, zeigt sich später",
                "-1 Unfall oder Störung: Was das kostet, steht noch nicht fest",
                "-1 Verzögerung: Einnahmen kommen später als gedacht",
                "+1 Abstieg aus dem Index: Fonds müssen verkaufen, am Geschäft ändert sich nichts",
                "+2 Abspaltung: Steht der neue Teil schon als eigene Aktie im Handel, ist der Abschlag dafür kein Verlust"), said);
    }

    @Test void figuresWithinDaysDecideMoreThanTheChart() {
        company = new PullbackFacts(TODAY.plusDays(1), true, 55.0, "2025", new PullbackFacts.Insiders(TODAY.minusDays(90), 2, 1_300_000, 0, 0, "USD"));
        assertEquals("abwarten: Quartalszahlen morgen", verdict().text());
        List<PullbackPoint> points = Judge.points(facts());
        assertTrue(points.stream().anyMatch(point -> !point.speaksFor() && point.text().startsWith("Quartalszahlen am Di 17.03.")), points.toString());
        assertTrue(points.stream().anyMatch(point -> point.speaksFor() && point.text().equals("Eigenkapitalquote 55 %, solide finanziert")), points.toString());
        assertTrue(points.stream().anyMatch(point -> point.speaksFor() && point.text().startsWith("2 Personen aus der Führung kauften seit Di 16.12. für 1,3 Mio. $")), points.toString());
        assertEquals(3, points.getFirst().weight(), "the heaviest first");
    }

    @Test void aDividendIsNoLoss() {
        adjustment = new PriceAdjustment(PriceAdjustment.Kind.DIVIDEND, TODAY, -7, "7,00 $ je Aktie", true);
        turn = Turn.FALLING;
        assertEquals("kein echter Verlust: Dividendenabschlag", verdict().text());
        assertTrue(Judge.points(facts()).getFirst().text().startsWith("Kein echter Verlust"));
    }

    @Test void aSmallFallIsNoOccasionAndARiseNoneAtAll() {
        drop = new PullbackDrop(-0.4, 99.6, null, 100, TODAY.minusDays(3), TODAY, TODAY, -0.4);
        assertEquals("abwarten: nur ein kleiner Rückgang", verdict().text());
        turn = Turn.FALLING;
        average = 140.0;
        assertEquals(Stance.AVOID, verdict().stance(), "a falling knife stays one on a quiet day");
        drop = new PullbackDrop(0.7, 100.7, null, 100, TODAY.minusDays(3), TODAY, TODAY, 0.7);
        assertNull(verdict());
    }

    private List<String> about(double profit, Double growth) {
        company = new PullbackFacts(null, false, null, "", null, new PullbackFacts.Business(profit, "USD", growth, LocalDate.of(2025, 12, 31), "Demo-Daten"));
        return Judge.points(facts()).stream().filter(point -> point.basis().equals("Demo-Daten, bis 31.12.2025")).map(point -> (point.speaksFor() ? "+ " : "- ") + point.text()).toList();
    }

    @Test void whatTheCompanyEarnsSpeaksForOrAgainstIt() {
        assertEquals(List.of("- Macht Verlust: 40,0 Mio. $ in zwölf Monaten"), about(-40e6, 30.0));
        assertEquals(List.of("+ Gewinn zuletzt 18 % höher als ein Jahr davor"), about(70e6, 18.0));
        assertEquals(List.of("+ Gewinn zuletzt mehr als dreimal so hoch wie ein Jahr davor"), about(70e6, 900.0));
        assertEquals(List.of("- Gewinn zuletzt 25 % niedriger als ein Jahr davor"), about(70e6, -25.0));
        assertEquals(List.of(), about(70e6, 3.0), "as good as unchanged");
        assertEquals(List.of(), about(70e6, null));
    }

    @Test void withoutPricesThereIsNoVerdict() {
        assertNull(Judge.verdict(new Judge.Facts(PullbackSpan.TODAY, DROP, "USD", null, null, null, null, null, null, null, TODAY)));
        assertTrue(Judge.points(new Judge.Facts(PullbackSpan.TODAY, DROP, "USD", null, null, null, null, null, null, null, TODAY)).isEmpty());
    }
}
