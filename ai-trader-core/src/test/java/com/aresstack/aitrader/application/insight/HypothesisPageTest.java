package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.insight.method.GeopoliticalMethod;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Finding.Kind;
import com.aresstack.aitrader.domain.insight.Finding.Signal;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Hypothesis.Direction;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import com.aresstack.aitrader.domain.insight.ReportSection;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The page of a hypothesis: what is measured, what it is weighed by, and what is said about it. */
class HypothesisPageTest {
    private static final Hypothesis.Security CHIP = new Hypothesis.Security("DEMO00000001", "", "Demo Chip AG"), SOFT = new Hypothesis.Security("DEMO00000002", "", "Demo Software SE");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);

    private Instant now = Instant.parse("2026-12-01T09:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final InMemoryInsightStore store = new InMemoryInsightStore();
    /** The closes of each security, one a day up to 24 December. */
    private final Map<Hypothesis.Security, double[]> closes = new LinkedHashMap<>();
    private final Evidence evidence = new Evidence() {
        @Override public Optional<Prices> prices(Hypothesis.Security security, int sessions) {
            double[] prices = closes.get(security);
            if (prices == null) return Optional.empty();
            List<Bar> bars = new ArrayList<>();
            for (int index = Math.max(0, prices.length - sessions); index < prices.length; index++) bars.add(new Bar(LocalDate.of(2026, 12, 24).minusDays(prices.length - 1 - index), BigDecimal.valueOf(prices[index]), BigDecimal.TEN));
            return Optional.of(new Prices("broker-daily", "Xetra", "EUR", bars));
        }

        @Override public Headlines headlines(Instant since) { return new Headlines("news", List.of(), ""); }
        @Override public Optional<SecurityFundamentals> fundamentals(String isin) { return Optional.empty(); }
    };
    private final Insights insights = new Insights(AnalysisCatalog.standard(), store, store, store, store, evidence, InsightModel.none(), clock, "");

    private Hypothesis hypothesis(Direction direction, List<Hypothesis.Security> securities, String... refutation) {
        return insights.save(new Hypothesis("", 0, "Zölle treffen Chipwerte", "Neue Zölle belasten Hersteller.", direction, List.of("US"), List.of(), securities, "6 Monate",
                List.of(refutation), null, null, now));
    }

    /** From the wording on 1 December the first falls from 100 to 90 after a high of 104, the second rises from 50 to 60. */
    private void prices() {
        double[] falling = new double[80], rising = new double[80];
        for (int index = 0; index < 80; index++) {
            falling[index] = index < 57 ? 100 : index == 60 ? 104 : index == 79 ? 90 : 97;
            rising[index] = index < 57 ? 50 : index == 79 ? 60 : 52;
        }
        closes.put(CHIP, falling);
        closes.put(SOFT, rising);
        now = Instant.parse("2026-12-28T12:00:00Z");
    }

    @Test void theCourseSinceItWasWordedIsMeasuredAgainstWhatItExpects() {
        Hypothesis hypothesis = hypothesis(Direction.FALLING, List.of(CHIP, SOFT));
        assertEquals("", insights.page(hypothesis).balance(), "nothing is measured yet, so nothing is claimed");
        prices();
        insights.refresh(hypothesis, false);
        HypothesisPage page = insights.page(hypothesis);
        assertEquals(LocalDate.of(2026, 12, 1), page.worded());
        assertEquals(List.of(CHIP, SOFT), page.courses().stream().map(PriceCourse::security).toList());
        PriceCourse chip = page.courses().getFirst();
        assertEquals("100,00 € am 1. Dezember", HypothesisWords.price(chip, chip.start(), TODAY));
        assertEquals("90,00 € am 24. Dezember", HypothesisWords.price(chip, chip.end(), TODAY));
        assertEquals("wie erwartet", HypothesisWords.verdict(chip, Direction.FALLING));
        assertEquals("anders als erwartet", HypothesisWords.verdict(page.courses().getLast(), Direction.FALLING));
        assertEquals("Zwischendurch bis zu 4 % über dem Kurs vom Anfang", HypothesisWords.against(chip, Direction.FALLING).replace(",0", ""));
        assertEquals("1 von 2 wie erwartet", page.balance());
        // A new wording does not start the measurement anew.
        Hypothesis reworded = insights.save(new Hypothesis(hypothesis.id(), 0, "Zölle treffen Hersteller", "", Direction.FALLING, List.of("US"), List.of(), List.of(CHIP), "", List.of(), null, null, now));
        assertEquals(LocalDate.of(2026, 12, 1), insights.page(reworded).worded());
        assertEquals("wie erwartet", insights.page(reworded).balance());
    }

    @Test void oneThatWasWordedLongAgoIsMeasuredFromItsFirstDay() {
        now = Instant.parse("2025-06-02T09:00:00Z");
        Hypothesis hypothesis = hypothesis(Direction.FALLING, List.of(CHIP), "Kurs von Demo Chip AG über 120");
        // From 100 up to 130 in the first summer, and down to 80 long before the price picture looks back.
        double[] prices = new double[600];
        for (int index = 0; index < prices.length; index++) prices[index] = index < 60 ? 100 : index < 90 ? 130 : 80;
        closes.put(CHIP, prices);
        now = Instant.parse("2026-12-28T12:00:00Z");
        insights.refresh(hypothesis, false);
        HypothesisPage page = insights.page(hypothesis);
        PriceCourse course = page.courses().getFirst();
        assertEquals(LocalDate.of(2025, 6, 2), course.start().day());
        assertFalse(course.late());
        assertEquals(-20, course.change(), 0.001);
        assertTrue(page.refuted(), "that it was refuted in the first summer is not forgotten");
        assertEquals(LocalDate.of(2025, 7, 3), page.criteria().getFirst().met().day());
    }

    @Test void whatWouldRefuteItIsCheckedAndSaidInASentence() {
        Hypothesis hypothesis = hypothesis(Direction.FALLING, List.of(CHIP, SOFT), "Die Zölle werden ausgesetzt.", "Demo Software SE seit der Fassung über +10 %", "Kurs von Demo Chip AG über 110",
                "Demo Chip AG seit der Fassung unter -50 %");
        assertEquals(List.of(Criterion.State.YOURS, Criterion.State.UNMEASURED, Criterion.State.UNMEASURED, Criterion.State.UNMEASURED), insights.page(hypothesis).criteria().stream().map(Criterion::state).toList());
        prices();
        insights.refresh(hypothesis, false);
        HypothesisPage page = insights.page(hypothesis);
        assertTrue(page.refuted());
        assertEquals(List.of("Die Zölle werden ausgesetzt: selbst zu prüfen", "Demo Software SE steigt um mehr als 10 %: eingetreten am 24. Dezember bei 60,00 €",
                "Demo Chip AG schließt über 110,00 €: nicht eingetreten, zuletzt 90,00 €", "Demo Chip AG fällt um mehr als 50 %: nicht eingetreten, zuletzt \u221210 %"),
                page.criteria().stream().map(criterion -> HypothesisWords.wording(criterion) + ": " + HypothesisWords.state(criterion, TODAY).replace("10,0", "10")).toList());
    }

    @Test void whatSpeaksForItAndAgainstItIsGroupedBySecurityAndTheReviewCountsForNeither() {
        Hypothesis hypothesis = hypothesis(Direction.FALLING, List.of(CHIP, SOFT));
        prices();
        insights.refresh(hypothesis, false);
        HypothesisPage page = insights.page(hypothesis);
        assertTrue(page.directed());
        assertEquals(List.of(CHIP), page.supporting().stream().map(HypothesisPage.Side::security).toList());
        assertEquals(List.of(SOFT), page.contradicting().stream().map(HypothesisPage.Side::security).toList());
        assertTrue(page.contradicting().stream().flatMap(side -> side.findings().stream()).allMatch(finding -> finding.signal() == Signal.UP));
        assertTrue(page.sheets().stream().noneMatch(sheet -> sheet.report().kind() == ReportKind.REVIEW || sheet.report().kind() == ReportKind.SYNTHESIS), "their content is on the page itself");
        assertEquals("Nachrichtenlage", page.sheets().getFirst().title());
        assertEquals("", page.sheets().getFirst().subject());
        assertEquals(List.of("Demo Chip AG", "Demo Chip AG", "Demo Software SE", "Demo Software SE"), page.sheets().stream().skip(1).map(HypothesisPage.Sheet::subject).toList());
        assertEquals(page.missing().size(), page.missing().stream().distinct().count());
        HypothesisPage open = insights.page(insights.save(new Hypothesis(hypothesis.id(), 0, "Offen", "", Direction.OPEN, List.of(), List.of(), List.of(CHIP, SOFT), "", List.of(), null, null, now)));
        assertFalse(open.directed());
        assertEquals(List.of(SOFT), open.supporting().stream().map(HypothesisPage.Side::security).toList(), "without a direction the first side is rising prices");
        assertEquals("2 Kurse gemessen", open.balance());
    }

    @Test void anAssessmentStaysReadableWhenNewerFindingsArrive() {
        Hypothesis hypothesis = hypothesis(Direction.FALLING, List.of(CHIP));
        prices();
        insights.refresh(hypothesis, false);
        assertNull(insights.page(hypothesis).assessment());
        assess(hypothesis, "Urteil: Gut belegt.", "Ohne Überschrift.");
        Assessment assessment = insights.page(hypothesis).assessment();
        assertEquals(List.of(new Assessment.Paragraph("Urteil", "Gut belegt."), new Assessment.Paragraph("", "Ohne Überschrift.")), assessment.paragraphs());
        assertEquals("", assessment.outdated());
        insights.run(GeopoliticalMethod.ID, hypothesis, null, null, true);
        insights.refresh(hypothesis, false);
        Assessment older = insights.page(hypothesis).assessment();
        assertEquals(assessment.report().ref(), older.report().ref(), "a summary without an assessment does not take its place");
        assertEquals("Seither gibt es neuere Daten.", older.outdated());
        assess(hypothesis, "Urteil: Schlechter belegt.");
        Assessment newest = insights.page(hypothesis).assessment();
        assertEquals(2, newest.versions().size());
        assertEquals("", newest.outdated());
        assertEquals("Seither gibt es neuere Daten.", newest.showing(newest.versions().getLast()).outdated());
        assertEquals("Gut belegt.", newest.showing(newest.versions().getLast()).paragraphs().getFirst().text());
        String text = ReportText.render(insights.page(hypothesis), now);
        assertTrue(text.contains("Einschätzung der Berater vom 28. Dezember\n- Urteil: Schlechter belegt.\n"), text);
        assertTrue(text.contains("Kurse seither\n- Demo Chip AG: 100,00 € am 1. Dezember, 90,00 € am 24. Dezember, "), text);
    }

    @Test void anAssessmentOfAnotherWordingIsNoneOfThisOne() {
        Hypothesis hypothesis = hypothesis(Direction.FALLING, List.of(CHIP));
        prices();
        insights.refresh(hypothesis, false);
        assess(hypothesis, "Urteil: Gut belegt.");
        now = now.plusSeconds(60);
        Hypothesis confirmed = insights.save(hypothesis.in(Hypothesis.State.CONFIRMED, now));
        insights.refresh(confirmed, false);
        assertEquals("", insights.page(confirmed).assessment().outdated(), "what became of it changes nothing about what was assessed");
        now = now.plusSeconds(60);
        // The findings stay the same: none of them is about the reason the user gives.
        Hypothesis reworded = insights.save(new Hypothesis(hypothesis.id(), 0, hypothesis.title(), "Die Nachfrage aus Autos bricht weg.", hypothesis.direction(), hypothesis.countries(), hypothesis.sectors(),
                hypothesis.instruments(), hypothesis.horizon(), hypothesis.refutation(), null, null, now));
        insights.refresh(reworded, false);
        assertEquals("Die Hypothese wurde seither geändert.", insights.page(reworded).assessment().outdated());
        assertTrue(ReportText.render(insights.page(reworded), now).contains("Einschätzung der Berater vom 28. Dezember. Die Hypothese wurde seither geändert.\n- Urteil: Gut belegt.\n"));
        assess(reworded, "Urteil: Offen.");
        assertEquals("", insights.page(reworded).assessment().outdated());
    }

    private void assess(Hypothesis hypothesis, String... paragraphs) {
        now = now.plusSeconds(60);
        Report summary = insights.report("synthesis/" + hypothesis.subject()).orElseThrow();
        List<ReportSection> sections = new ArrayList<>(summary.sections());
        sections.add(new ReportSection("Einschätzung", List.of(paragraphs).stream().map(text -> new Finding(Kind.AI_CONCLUSION, Signal.NONE, text, "Sprachmodell")).toList()));
        insights.file(new Report(summary.id(), 0, summary.kind(), summary.subject(), summary.hypothesisId(), summary.title(), now, null, null, now, summary.methodId(), summary.methodVersion(),
                Map.of("model", "ja"), summary.sources(), insights.partials(hypothesis).stream().map(Report::ref).toList(), summary.summary(), sections));
    }

    @Test void theOverviewPutsOpenOnesFirstAndKeepsReportsOfNoHypothesisApart() {
        Hypothesis first = hypothesis(Direction.FALLING, List.of(CHIP));
        now = now.plusSeconds(60);
        Hypothesis second = insights.save(new Hypothesis("", 0, "Zweite", "", Direction.RISING, List.of(), List.of(), List.of(CHIP), "", List.of(), null, null, now));
        now = now.plusSeconds(60);
        insights.save(new Hypothesis("", 0, "Erledigt", "", Direction.RISING, List.of(), List.of(), List.of(), "", List.of(), Hypothesis.State.CLOSED, null, now));
        prices();
        insights.run("technical_picture", null, SOFT, null, false);
        insights.refresh(first, false);
        Insights.Overview overview = insights.overview();
        assertEquals(List.of(second.id(), first.id()), overview.pages().stream().limit(2).map(page -> page.hypothesis().id()).toList());
        assertEquals("Erledigt", overview.pages().getLast().hypothesis().title());
        assertEquals(List.of("Kursbild, Demo Software SE"), overview.others().stream().map(sheet -> sheet.title() + ", " + sheet.subject()).toList());
        assertEquals("eigene Berechnung", insights.sourceName("technical_picture v1.0"));
        assertEquals("Tageskurse", insights.sourceName("broker-daily"));
        assertEquals("Demo-Agentur", insights.sourceName("Demo-Agentur"));
    }
}
