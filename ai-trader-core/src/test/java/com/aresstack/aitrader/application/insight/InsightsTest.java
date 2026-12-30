package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.application.insight.method.FundamentalMethod;
import com.aresstack.aitrader.application.insight.method.GeopoliticalMethod;
import com.aresstack.aitrader.application.insight.method.ReviewMethod;
import com.aresstack.aitrader.application.insight.method.SynthesisMethod;
import com.aresstack.aitrader.application.insight.method.TechnicalMethod;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.CountryLink;
import com.aresstack.aitrader.domain.insight.Finding;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Report;
import com.aresstack.aitrader.domain.insight.ReportKind;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InsightsTest {
    private static final String ISIN = "DEMO00000001";
    private static final Hypothesis.Security SHARE = new Hypothesis.Security(ISIN, "", "Demo Chip AG");

    /** A clock the test moves forward. */
    private static final class Ticking extends Clock {
        Instant now = Instant.parse("2026-12-28T12:00:00Z");

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final Ticking clock = new Ticking();
    private final InMemoryInsightStore store = new InMemoryInsightStore();
    private int priceReads;
    private boolean withData = true;
    /** The day of the last close there is, and the last trading day that is over; null when nobody knows. */
    private LocalDate newest = LocalDate.of(2026, 12, 24), over;
    /** The same for a security that has a home market of its own, by its ISIN. */
    private final Map<String, LocalDate> newestOf = new HashMap<>(), overOf = new HashMap<>();
    /** The source of the news answers and has nothing. */
    private boolean silent;
    /** Why the source of the news did not answer; empty when it did. */
    private String unread = "";
    private final List<FundamentalFigure> more = new ArrayList<>();
    private final Evidence evidence = new Evidence() {
        @Override public Optional<Prices> prices(Hypothesis.Security security, int sessions) {
            priceReads++;
            if (!withData) return Optional.empty();
            List<Bar> bars = new ArrayList<>();
            LocalDate day = LocalDate.of(2026, 12, 24).minusDays(259);
            // A steady rise of 0.2 % a day: every horizon is positive and the price is above both averages.
            double close = 50;
            for (int index = 0; !day.plusDays(index).isAfter(newestOf.getOrDefault(security.isin(), newest)); index++) {
                close *= 1.002;
                bars.add(new Bar(day.plusDays(index), BigDecimal.valueOf(close), BigDecimal.valueOf(1000 + index)));
            }
            return Optional.of(new Prices("broker-daily", "Xetra", "EUR", bars));
        }

        @Override public Optional<LocalDate> closed(Hypothesis.Security security) {
            return Optional.ofNullable(overOf.getOrDefault(security.isin(), over));
        }

        @Override public Headlines headlines(Instant since) {
            if (silent || !unread.isEmpty()) return new Headlines("news", List.of(), unread);
            return new Headlines("news", List.of(
                    new NewsHeadline("1", clock.now.minus(Duration.ofDays(1)), "USA verhängen neue Zölle auf Halbleiter aus China", "Demo-Agentur"),
                    new NewsHeadline("2", clock.now.minus(Duration.ofDays(2)), "China prüft Sanktionen gegen US-Firmen", "Demo-Agentur"),
                    new NewsHeadline("3", clock.now.minus(Duration.ofDays(3)), "Quartalszahlen ohne Ortsangabe", "Demo-Agentur"),
                    new NewsHeadline("4", clock.now.minus(Duration.ofDays(40)), "Alte Meldung aus China", "Demo-Agentur")), "");
        }

        @Override public Optional<SecurityFundamentals> fundamentals(String isin) {
            if (!withData) return Optional.empty();
            // As the providers list them: the newest year first.
            List<FundamentalFigure> figures = new ArrayList<>(List.of(
                    new FundamentalFigure("Umsatz", "2027e", new BigDecimal("170"), "Mio. EUR", FundamentalFigure.Kind.ESTIMATE, null),
                    new FundamentalFigure("Umsatz", "2026e", new BigDecimal("150"), "Mio. EUR", FundamentalFigure.Kind.ESTIMATE, null),
                    figure("Umsatz", "2025", "130", "Mio. EUR"), figure("Umsatz", "2024", "100", "Mio. EUR"),
                    figure("Gewinn je Aktie", "2025", "1.50", "EUR"), figure("Gewinn je Aktie", "2024", "2.00", "EUR")));
            figures.addAll(more);
            return Optional.of(new SecurityFundamentals(isin, "", "Demo Chip AG", clock.now.minus(Duration.ofDays(2)), "Demo-Informer", "",
                    DataAvailability.AVAILABLE, true, null, figures, List.of(), null));
        }
    };

    private static FundamentalFigure figure(String name, String period, String value, String unit) {
        return new FundamentalFigure(name, period, new BigDecimal(value), unit, FundamentalFigure.Kind.HISTORICAL, null);
    }

    /** A language model that answers with the given text and remembers what it was told. */
    private static InsightModel model(List<String> seen, String answer) {
        return new InsightModel() {
            @Override public boolean available() { return true; }
            @Override public Price price(String brief, String material) { return new Price("höchstens 2 US-Cent", ""); }
            @Override public String conclude(String brief, String material) {
                seen.add(material);
                return answer;
            }
        };
    }

    private Insights insights(InsightModel model) {
        return new Insights(AnalysisCatalog.standard(), store, store, store, store, evidence, model, clock, "");
    }

    private Hypothesis hypothesis(Insights insights) {
        return insights.save(new Hypothesis("", 0, "Zölle treffen Chipwerte", "Neue US-Zölle belasten Halbleiterhersteller mit Absatz in China.",
                Hypothesis.Direction.FALLING, List.of("us", "CN"), List.of("Halbleiter"), List.of(SHARE), "6 Monate",
                List.of("Zölle werden ausgesetzt"), null, null, clock.now));
    }

    @Test void aStoredReportIsReusedUntilItIsOutdatedAndOlderVersionsStay() {
        Insights insights = insights(InsightModel.none());
        Insights.Outcome first = insights.run(TechnicalMethod.ID, null, SHARE, null, false);
        assertFalse(first.reused());
        assertEquals(1, first.report().version());
        assertEquals("technical/isin:" + ISIN, first.report().id());

        Insights.Outcome second = insights.run(TechnicalMethod.ID, null, SHARE, null, false);
        assertTrue(second.reused(), "a current report is not computed again");
        assertEquals(1, priceReads);

        clock.now = clock.now.plus(Duration.ofHours(13));
        assertFalse(insights.freshness(first.report()).current());
        Insights.Outcome third = insights.run(TechnicalMethod.ID, null, SHARE, null, false);
        assertFalse(third.reused());
        assertEquals(2, third.report().version());
        assertEquals(2, insights.versions(first.report().id()).size(), "the earlier version is kept");
        assertEquals(1, insights.report(first.report().id(), 1).orElseThrow().version());

        assertFalse(insights.run(TechnicalMethod.ID, null, SHARE, Map.of("sessions", "120"), false).reused(),
                "other parameters are another result");
    }

    @Test void aNewCloseIsFetchedAndNoVersionIsWrittenBeforeItIsThere() {
        Insights insights = insights(InsightModel.none());
        Hypothesis hypothesis = hypothesis(insights);
        over = newest;
        Report first = insights.run(TechnicalMethod.ID, hypothesis, SHARE, null, false).report();
        assertTrue(insights.freshness(first).current());

        clock.now = clock.now.plus(Duration.ofHours(7));
        over = LocalDate.of(2026, 12, 28);
        assertEquals("Seither gibt es einen neuen Schlusskurs.", insights.freshness(first).reason());
        assertTrue(insights.run(TechnicalMethod.ID, hypothesis, SHARE, null, false).reused(), "the day is over, but its close has not arrived yet");
        assertEquals(1, insights.versions(first.id()).size());

        newest = over;
        Insights.Outcome second = insights.run(TechnicalMethod.ID, hypothesis, SHARE, null, false);
        assertFalse(second.reused());
        assertEquals(LocalDate.of(2026, 12, 28), second.report().to());
        assertTrue(insights.freshness(second.report()).current());
    }

    @Test void aReviewIsMadeAnewWhenTheLastOfItsHomeMarketsHasClosed() {
        Insights insights = insights(InsightModel.none());
        Hypothesis.Security american = new Hypothesis.Security("US0000000001", "", "Demo Inc.");
        Hypothesis hypothesis = insights.save(new Hypothesis("", 0, "Rechenzentren brauchen Chips", "", Hypothesis.Direction.RISING, List.of(), List.of(), List.of(SHARE, american), "", List.of(), null, null,
                Instant.parse("2026-12-21T09:00:00Z")));
        // Half past six in Germany: Frankfurt has closed, New York still trades.
        clock.now = Instant.parse("2026-12-28T17:30:00Z");
        newest = over = LocalDate.of(2026, 12, 28);
        newestOf.put(american.isin(), LocalDate.of(2026, 12, 24));
        overOf.put(american.isin(), LocalDate.of(2026, 12, 24));
        Report evening = insights.run(ReviewMethod.ID, hypothesis, null, null, false).report();
        assertTrue(insights.freshness(evening).current(), "it knows every close there is");
        assertTrue(insights.run(ReviewMethod.ID, hypothesis, null, null, false).reused());

        clock.now = Instant.parse("2026-12-28T21:40:00Z");
        overOf.put(american.isin(), over);
        assertEquals("Seither gibt es einen neuen Schlusskurs.", insights.freshness(evening).reason());
        assertTrue(insights.run(ReviewMethod.ID, hypothesis, null, null, false).reused(), "New York has closed, but the close has not arrived yet");
        newestOf.put(american.isin(), newest);
        Report night = insights.run(ReviewMethod.ID, hypothesis, null, null, false).report();
        assertEquals(2, night.version());
        assertTrue(insights.freshness(night).current());
    }

    @Test void whatFoundNothingIsTriedAgainTheNextTime() {
        Insights insights = insights(InsightModel.none());
        withData = false;
        Report nothing = insights.run(FundamentalMethod.ID, null, SHARE, null, false).report();
        assertEquals("Beim letzten Mal waren keine Daten da.", insights.freshness(nothing).reason());
        assertTrue(insights.run(FundamentalMethod.ID, null, SHARE, null, false).reused(), "still nothing is no new version");
        withData = true;
        Insights.Outcome found = insights.run(FundamentalMethod.ID, null, SHARE, null, false);
        assertFalse(found.reused());
        assertEquals(2, found.report().version());
        assertTrue(insights.freshness(found.report()).current());
    }

    @Test void theTechnicalPictureComputesReturnsAndKeepsThemInTheDataStore() {
        Insights insights = insights(InsightModel.none());
        Report report = insights.run(TechnicalMethod.ID, null, SHARE, null, false).report();
        assertEquals(ReportKind.TECHNICAL, report.kind());
        assertEquals(LocalDate.of(2026, 12, 24), report.to());
        assertTrue(report.sources().contains("broker-daily"));
        assertTrue(report.findings().stream().anyMatch(finding -> finding.signal() == Finding.Signal.UP));
        assertTrue(report.findings().stream().noneMatch(finding -> finding.signal() == Finding.Signal.DOWN));
        // 21 trading days at 0.2 % a day
        double month = store.read("isin:" + ISIN, "return_1m", null, null).get(0).number().doubleValue();
        assertEquals((Math.pow(1.002, 21) - 1) * 100, month, 0.001);
        assertTrue(insights.sources().stream().anyMatch(source -> source.id().equals(TechnicalMethod.ID) && source.observations() > 0));
    }

    @Test void fundamentalsSeparateReportedFiguresFromTheProvidersEstimates() {
        Report report = insights(InsightModel.none()).run(FundamentalMethod.ID, null, SHARE, null, false).report();
        List<Finding> findings = report.findings();
        assertTrue(findings.stream().anyMatch(finding -> finding.kind() == Finding.Kind.FACT && finding.signal() == Finding.Signal.UP
                && finding.text().startsWith("Umsatz")));
        assertTrue(findings.stream().anyMatch(finding -> finding.kind() == Finding.Kind.FACT && finding.signal() == Finding.Signal.DOWN
                && finding.text().startsWith("Gewinn je Aktie")));
        assertTrue(findings.stream().anyMatch(finding -> finding.kind() == Finding.Kind.ASSUMPTION && finding.text().contains("geschätzt für 2026")), findings.toString());
    }

    @Test void onlyWholeYearsAreComparedAndARatioIsNoGrowth() {
        more.addAll(List.of(figure("Umsatz", "Q3 2026", "40", "Mio. EUR"), figure("Umsatz", "letzte 12 Monate", "155", "Mio. EUR"), figure("Bilanzsumme", "2025", "41628", "Mio. USD"),
                figure("Kurs-Gewinn-Verhältnis", "2024", "10", ""), figure("Kurs-Gewinn-Verhältnis", "2025", "20", ""),
                figure("Dividendenrendite", "2024", "2", "%"), figure("Dividendenrendite", "2025", "4", "%")));
        Report report = insights(InsightModel.none()).run(FundamentalMethod.ID, null, SHARE, null, false).report();
        assertTrue(report.findings().stream().anyMatch(finding -> finding.text().equals("Umsatz: 130 Mio. € (2025), 30 % mehr als 2024.")), report.toString());
        assertTrue(report.findings().stream().anyMatch(finding -> finding.text().equals("Bilanzsumme: 41,6 Mrd. $ (2025).")), "a large sum in the largest unit: " + report);
        assertTrue(report.findings().stream().noneMatch(finding -> finding.text().contains("Q3") && finding.signal() != Finding.Signal.NONE), "a quarter is not a year");
        assertEquals(2, report.findings().stream().filter(finding -> finding.signal() != Finding.Signal.NONE).count(), "a higher price for the profit is no better business");
    }

    @Test void theDossierPlacesHeadlinesInTheHypothesisCountriesByTopic() {
        Insights insights = insights(InsightModel.none());
        Report report = insights.run(GeopoliticalMethod.ID, hypothesis(insights), null, null, false).report();
        assertEquals(List.of("USA", "China", "Branchen", "Betroffene Unternehmen", "Datenlücken"),
                report.sections().stream().map(section -> section.title()).toList());
        String china = report.sections().get(1).findings().get(0).text();
        assertTrue(china.startsWith("2 Meldungen"), china);
        assertTrue(china.contains("Handelspolitik 1") && china.contains("Sanktionen 1"), china);
        assertTrue(report.findings().stream().noneMatch(finding -> finding.text().contains("Alte Meldung")), "outside the period");
        assertEquals(2, store.read("country:CN", "headlines_14d", null, null).get(0).number().intValue());
    }

    @Test void theSynthesisSortsFindingsByTheHypothesisAndFollowsItsPartialReports() {
        Insights insights = insights(InsightModel.none());
        Hypothesis hypothesis = hypothesis(insights);
        List<Insights.Outcome> outcomes = insights.refresh(hypothesis, false);
        assertEquals(5, outcomes.size());
        Report synthesis = outcomes.get(4).report();
        assertEquals(ReportKind.SYNTHESIS, synthesis.kind());
        assertEquals(4, synthesis.basedOn().size());
        // The hypothesis expects falling prices: the rising chart contradicts it, the falling profit supports it.
        assertTrue(section(synthesis, "Dagegen").stream().anyMatch(finding -> finding.text().contains("200 Handelstage")));
        assertTrue(section(synthesis, "Dafür").stream().anyMatch(finding -> finding.text().startsWith("Gewinn je Aktie")));
        assertTrue(synthesis.sections().stream().noneMatch(section -> section.title().equals("Einschätzung")), "nobody asked for an assessment");

        assertTrue(insights.refresh(hypothesis, false).stream().allMatch(Insights.Outcome::reused), "nothing changed, nothing computed");

        // A newer partial report makes the synthesis outdated, and only then is it written again.
        insights.run(TechnicalMethod.ID, hypothesis, SHARE, null, true);
        assertFalse(insights.freshness(synthesis).current());
        Report renewed = insights.run(SynthesisMethod.ID, hypothesis, null, null, false).report();
        assertEquals(2, renewed.version());
        assertTrue(renewed.basedOn().stream().anyMatch(ref -> ref.reportId().startsWith("technical/") && ref.version() == 2));
    }

    @Test void onlyAnAssessmentAsksTheModelAndItsAnswerIsMarkedAsItsConclusion() {
        List<String> seen = new ArrayList<>();
        Insights insights = insights(model(seen, "Urteil: Die Befunde tragen die Hypothese nur teilweise. Der Umsatz stieg um 30 %.\n\nDagegen: Der Kurs steigt. Er steht bald bei 999 €."));
        Hypothesis hypothesis = hypothesis(insights);
        insights.refresh(hypothesis, false);
        insights.refresh(hypothesis, true);
        insights.page(hypothesis);
        assertEquals("höchstens 2 US-Cent", insights.price(hypothesis).words());
        assertTrue(seen.isEmpty(), "bringing it up to date, reading it and asking for the price cost nothing");

        Report synthesis = insights.assess(hypothesis);
        assertEquals(1, seen.size());
        assertEquals(2, synthesis.count(Finding.Kind.AI_CONCLUSION));
        assertTrue(synthesis.sources().contains("Sprachmodell"));
        assertTrue(seen.getFirst().contains("Zölle werden ausgesetzt") && seen.getFirst().contains("Befunde gegen die Hypothese"));
        List<Finding> assessment = section(synthesis, "Einschätzung");
        assertEquals("Urteil: Die Befunde tragen die Hypothese nur teilweise. Der Umsatz stieg um 30 %.", assessment.get(0).text());
        assertEquals("Dagegen: Der Kurs steigt.", assessment.get(1).text(), "a price that stands in no finding is left out");
        assertEquals("Ein Satz wurde verworfen, weil eine Zahl darin in keinem Befund steht.", assessment.get(2).text());

        assertTrue(insights.refresh(hypothesis, false).stream().allMatch(Insights.Outcome::reused), "the summary with an assessment says all the one without it would");
        assertEquals(1, seen.size());
    }

    @Test void whyThereIsNoAssessmentIsSaid() {
        Insights without = insights(InsightModel.none());
        Hypothesis hypothesis = hypothesis(without);
        assertFalse(without.price(hypothesis).possible());
        assertThrows(IllegalStateException.class, () -> without.assess(hypothesis));
        Insights silent = insights(new InsightModel() {
            @Override public boolean available() { return true; }
            @Override public String conclude(String brief, String material) { throw new IllegalStateException("Das Tageslimit ist erreicht."); }
        });
        assertEquals("Das Sprachmodell hat nicht geantwortet: Das Tageslimit ist erreicht.", assertThrows(IllegalStateException.class, () -> silent.assess(hypothesis)).getMessage());
    }

    @Test void withoutAConnectionTheLastGoodReportStaysTheNewest() {
        Insights insights = insights(InsightModel.none());
        Hypothesis hypothesis = hypothesis(insights);
        insights.refresh(hypothesis, false);
        List<String> before = insights.reports(hypothesis).stream().map(report -> report.ref() + " " + report.summary()).sorted().toList();
        withData = false;
        clock.now = clock.now.plus(Duration.ofDays(3));
        insights.update(hypothesis, false);
        assertEquals(before.stream().filter(line -> line.startsWith("technical") || line.startsWith("fundamental")).toList(),
                insights.reports(hypothesis).stream().map(report -> report.ref() + " " + report.summary()).sorted().filter(line -> line.startsWith("technical") || line.startsWith("fundamental")).toList());
        assertFalse(insights.freshness(insights.report("technical/isin:" + ISIN).orElseThrow()).current(), "but it is not taken for a current one");
    }

    @Test void noNewsIsAnAnswerAndASourceThatFailedIsNone() {
        Insights insights = insights(InsightModel.none());
        Hypothesis hypothesis = hypothesis(insights);
        insights.run(GeopoliticalMethod.ID, hypothesis, null, null, false);
        clock.now = clock.now.plus(Duration.ofHours(7));
        silent = true;
        Insights.Outcome quiet = insights.run(GeopoliticalMethod.ID, hypothesis, null, null, false);
        assertFalse(quiet.reused(), "what was reported before is out of date");
        assertEquals("Es liegen keine Meldungen vor.", quiet.report().summary());
        assertEquals(2, quiet.report().version());
        assertTrue(insights.freshness(quiet.report()).current());

        clock.now = clock.now.plus(Duration.ofHours(7));
        unread = "Die Nachrichten konnten nicht gelesen werden.";
        Insights.Outcome failed = insights.run(GeopoliticalMethod.ID, hypothesis, null, null, true);
        assertTrue(failed.reused());
        assertEquals(quiet.report().ref(), failed.report().ref(), "nobody knows better");
        // Whoever asks for something else gets no answer to another question.
        Insights.Outcome other = insights.run(GeopoliticalMethod.ID, hypothesis, null, Map.of("days", "3"), false);
        assertEquals("3", other.report().parameters().get("days"));
        assertTrue(other.report().findings().stream().anyMatch(finding -> finding.text().equals(unread)));
        assertEquals(2, insights.versions(quiet.report().id()).size(), "and nothing takes the place of the one that is there");
    }

    @Test void theDossierTiesTheHypothesisCountriesToItsSecuritiesThroughEnteredLinks() {
        Insights insights = insights(InsightModel.none());
        Hypothesis hypothesis = hypothesis(insights);
        Report before = insights.run(GeopoliticalMethod.ID, hypothesis, null, null, false).report();
        assertTrue(section(before, "Datenlücken").stream().anyMatch(finding -> finding.text().startsWith(
                "Ein Bezug von Demo Chip AG zu diesen Ländern ist nicht bekannt: USA, China.")), "an unknown tie is a gap, not a guess");
        assertTrue(section(before, "Datenlücken").stream().anyMatch(finding -> finding.text().contains("weder Standorte noch Absatzmärkte")));

        clock.now = clock.now.plusSeconds(60);
        String subject = SHARE.subject();
        insights.enter(new CountryLink(subject, "CN", CountryLink.Kind.SALES, new BigDecimal("27.5"), "", "Geschäftsbericht 2025",
                CountryLink.Origin.MANUAL, clock.now));
        insights.enter(new CountryLink(subject, "US", CountryLink.Kind.SUPPLY, null, "Anlagenbauer", "Analystenpräsentation",
                CountryLink.Origin.MACHINE_SUGGESTED, clock.now));
        insights.enter(new CountryLink("isin:DEMO00000002", "CN", CountryLink.Kind.SITE, null, "", "Geschäftsbericht 2025", null, clock.now));
        assertFalse(insights.freshness(before).current(), "new links make the dossier outdated");

        Report after = insights.run(GeopoliticalMethod.ID, hypothesis, null, null, false).report();
        assertEquals(2, after.version());
        List<Finding> affected = section(after, "Betroffene Unternehmen");
        assertTrue(affected.stream().anyMatch(finding -> finding.kind() == Finding.Kind.FACT
                && finding.text().equals("Demo Chip AG: Absatzmarkt China, Anteil 27,5 %.") && finding.source().equals("Geschäftsbericht 2025")),
                affected.toString());
        assertTrue(affected.stream().anyMatch(finding -> finding.kind() == Finding.Kind.ASSUMPTION && finding.text().contains("Zulieferer")),
                "what an assistant entered stays an assumption");
        assertTrue(affected.stream().anyMatch(finding -> finding.text().contains("DEMO00000002")), "other companies tied to the country are named");
        assertTrue(after.findings().stream().noneMatch(finding -> finding.text().contains("nicht bekannt")));
    }

    @Test void derivedLinksComeFromTheIsinAndEnteredOnesNeedASource() {
        Insights insights = insights(InsightModel.none());
        List<CountryLink> links = insights.countries().of(new Hypothesis.Security("US0000000001", "", "Demo Inc."));
        assertEquals(1, links.size());
        assertEquals(CountryLink.Kind.SEAT, links.get(0).kind());
        assertEquals("US", links.get(0).country());
        assertEquals(CountryLink.Origin.DERIVED, links.get(0).origin());
        assertThrows(IllegalArgumentException.class, () -> insights.enter(
                new CountryLink("isin:US0000000001", "CN", CountryLink.Kind.SALES, null, "", "", null, clock.now)));
        assertThrows(IllegalArgumentException.class, () -> insights.enter(
                new CountryLink("isin:US0000000001", "US", CountryLink.Kind.SEAT, null, "", "Quelle", null, clock.now)));
    }

    @Test void theUnattendedRoundRenewsOutdatedPartialReportsAndNeverAsksTheModel() {
        List<String> asked = new ArrayList<>();
        Insights insights = insights(model(asked, "Urteil: Offen."));
        Hypothesis open = hypothesis(insights);
        insights.save(new Hypothesis("", 0, "Erledigt", "", null, List.of("US"), null, List.of(SHARE), "", null,
                Hypothesis.State.CLOSED, null, clock.now));
        insights.refresh(open, false);
        Report synthesis = insights.assess(open);
        assertEquals(1, asked.size());
        assertTrue(insights.upkeep().isEmpty(), "everything is current");

        clock.now = clock.now.plus(Duration.ofHours(13));
        List<Report> renewed = insights.upkeep();
        assertEquals(List.of(ReportKind.TECHNICAL, ReportKind.GEOPOLITICAL), renewed.stream().map(Report::kind).toList(),
                "the dossier and the price picture are past their time, the fundamentals are not, the closed hypothesis is left alone");
        assertEquals(1, asked.size(), "the model is asked only when the user starts it");
        assertFalse(insights.freshness(synthesis).current());
        assertEquals(synthesis.version(), insights.report(synthesis.id()).orElseThrow().version());
    }

    @Test void theReviewMeasuresThePricesSinceAgainstTheExpectedDirection() {
        Insights insights = insights(InsightModel.none());
        Hypothesis hypothesis = hypothesis(insights);
        // Worded on 28.12., the newest bar is from 24.12.: nothing to measure yet, and the report says so.
        Report early = insights.run(ReviewMethod.ID, hypothesis, null, null, false).report();
        assertEquals(ReportKind.REVIEW, early.kind());
        assertTrue(early.summary().startsWith("Noch nichts zu messen"), early.summary());
        assertTrue(early.findings().stream().anyMatch(finding -> finding.kind() == Finding.Kind.GAP));

        Report report = insights.run(ReviewMethod.ID, hypothesis, null, Map.of("since", "01.12.2026"), false).report();
        assertEquals(2, report.version());
        assertEquals(LocalDate.of(2026, 12, 1), report.from());
        assertEquals(LocalDate.of(2026, 12, 24), report.to());
        // 23 days at 0.2 % a day: +4.7 %, while the hypothesis expects falling prices.
        assertTrue(report.findings().stream().anyMatch(finding -> finding.text().contains("+4,7 %")
                && finding.text().contains("anders als erwartet") && finding.signal() == Finding.Signal.UP), report.toString());
        assertTrue(report.summary().contains("0 von 1"), report.summary());
        assertTrue(report.findings().stream().anyMatch(finding -> finding.text().contains("vor der ersten Fassung")));
        assertTrue(report.findings().stream().anyMatch(finding -> finding.text().equals("Zölle werden ausgesetzt: selbst zu prüfen.")));

        // A criterion in the fixed form is measured, free text stays the user's judgement.
        Hypothesis measured = insights.save(new Hypothesis(hypothesis.id(), 0, hypothesis.title(), hypothesis.statement(),
                hypothesis.direction(), hypothesis.countries(), hypothesis.sectors(), hypothesis.instruments(), hypothesis.horizon(),
                List.of("Zölle werden ausgesetzt", "Demo Chip AG seit der Fassung über +3 %", "Kurs von " + ISIN + " unter 10"),
                null, null, clock.now));
        Report checked = insights.run(ReviewMethod.ID, measured, null, Map.of("since", "2026-12-01"), false).report();
        List<Finding> criteria = section(checked, "Widerlegt, wenn");
        // 1.002^15 is the first close more than 3 % above the start: 16.12.
        assertTrue(criteria.get(1).text().startsWith("Demo Chip AG steigt um mehr als 3 %: eingetreten am 16. Dezember bei "), criteria.get(1).text());
        assertTrue(criteria.get(2).text().startsWith("Demo Chip AG schließt unter 10,00 €: nicht eingetreten, zuletzt "), criteria.get(2).text());
        assertEquals(Finding.Kind.ASSUMPTION, criteria.get(0).kind());
        assertTrue(checked.summary().endsWith("Ein Kriterium, das sie widerlegt, ist eingetreten."), checked.summary());
        assertEquals("Demo Chip AG seit der Fassung über +3 %",
                com.aresstack.aitrader.domain.insight.Threshold.parse("demo chip ag seit der Fassung über +3,0 %", List.of(SHARE)).orElseThrow().wording());

        Weighing weighing = Weighing.of(hypothesis, insights.partials(hypothesis));
        assertTrue(weighing.supporting().isEmpty() && weighing.contradicting().isEmpty(), "the review measures the hypothesis itself and counts for neither side");
    }

    @Test void missingDataIsStatedAsAGapInsteadOfFailing() {
        withData = false;
        Insights insights = insights(InsightModel.none());
        Report technical = insights.run(TechnicalMethod.ID, null, SHARE, null, false).report();
        assertTrue(technical.findings().stream().allMatch(finding -> finding.kind() == Finding.Kind.GAP));
        Report fundamental = insights.run(FundamentalMethod.ID, null, SHARE, null, false).report();
        assertTrue(fundamental.findings().stream().allMatch(finding -> finding.kind() == Finding.Kind.GAP));
    }

    @Test void theAssistantReadsRunsAndFilesThroughTheDesksTools() throws Exception {
        Insights insights = insights(InsightModel.none());
        DeskToolbox toolbox = new DeskToolbox();
        InsightTools.register(toolbox, insights);
        assertTrue(call(toolbox, "insight_methods", Map.of()).contains(TechnicalMethod.ID));
        String saved = call(toolbox, "insight_hypothesis_save", Map.of("title", "Zölle", "statement", "Zölle belasten Chips",
                "direction", "falling", "countries", "US, CN", "isins", ISIN, "refutation", "Zölle fallen; Einigung"));
        assertTrue(saved.startsWith("h-1 v1"), saved);
        assertEquals(Hypothesis.Origin.MACHINE_SUGGESTED, insights.hypothesis("h-1").orElseThrow().origin());
        String refreshed = call(toolbox, "insight_refresh", Map.of("hypothesis", "h-1"));
        assertEquals(5, refreshed.lines().count(), refreshed);
        assertTrue(call(toolbox, "insight_report", Map.of("id", "synthesis/hypothesis:h-1")).contains("Widerlegt, wenn"));
        String page = call(toolbox, "insight_hypothesis", Map.of("hypothesis", "h-1"));
        assertTrue(page.contains("Erwartet werden fallende Kurse.") && page.contains("- Zölle fallen (selbst zu prüfen)"), page);
        assertEquals("abgelegt als note/lieferkette v1", call(toolbox, "insight_report_file", Map.of("id", "lieferkette",
                "title", "Lieferkette", "hypothesis", "h-1", "summary", "Kurz.",
                "text", "# Lage\nFakt: Werk in Taiwan (Quelle: Geschäftsbericht)\nDas trifft die Marge.")));
        Report note = insights.report("note/lieferkette").orElseThrow();
        assertEquals(Finding.Kind.FACT, note.findings().get(0).kind());
        assertEquals("Geschäftsbericht", note.findings().get(0).source());
        assertEquals(Finding.Kind.AI_CONCLUSION, note.findings().get(1).kind(), "what the assistant does not mark is its conclusion");
        assertTrue(call(toolbox, "insight_reports", Map.of("hypothesis", "h-1")).contains("note/lieferkette"));
        assertEquals("eingetragen: Absatzmarkt CN", call(toolbox, "insight_country_link", Map.of("isin", ISIN, "country", "cn",
                "kind", "sales", "share", 30, "source", "Geschäftsbericht 2025")));
        String countries = call(toolbox, "insight_countries", Map.of("isin", ISIN));
        assertTrue(countries.contains("CN | Absatzmarkt | 30 % | - | Geschäftsbericht 2025 | Vorschlag der KI"), countries);
        assertEquals("zurückgezogen", call(toolbox, "insight_country_unlink", Map.of("isin", ISIN, "country", "CN", "kind", "sales")));
        assertFalse(call(toolbox, "insight_countries", Map.of("isin", ISIN)).contains("Absatzmarkt"), "only what is derived is left");
    }

    private static List<Finding> section(Report report, String title) {
        return report.sections().stream().filter(section -> section.title().equals(title)).findFirst().orElseThrow().findings();
    }

    private static String call(DeskToolbox toolbox, String name, Map<String, Object> arguments) throws Exception {
        return ((DeskToolResult.Text) toolbox.find(name).orElseThrow().handler().call(arguments)).text();
    }
}
