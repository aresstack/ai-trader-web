package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaFixtures;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Causes of a fall, hypotheses and the user's screener. */
class OtherSourcesTest {
    // ---- why it fell

    private static PullbackCase fall(CauseKind kind, SimilarCases cases, PriceAdjustment adjustment) {
        String isin = SourceFixtures.GERMAN.isin();
        PullbackStock stock = new PullbackStock(isin, "", new Instrument("I", "Demo", "", "EUR", isin, "", null, List.of(), "", "Aktie", ""),
                new Listing(new ListingId("L"), "I", "ETR", "Xetra", "EUR", BigDecimal.ONE), "", "de");
        CauseReport report = CauseReport.at("r", "Demo AG senkt Ausblick", "Demo-Agentur", Instant.parse("2026-03-06T09:00:00Z"), java.time.ZoneOffset.UTC, "https://example.org/r", "de", true);
        CauseFinding finding = kind == null ? CauseFinding.of(List.of(), List.of(), List.of(), SourceFixtures.NOW)
                : CauseFinding.of(List.of(new PullbackCause(kind, "", kind.reach() == CauseKind.Reach.PASSING ? List.of() : List.of(report), 0.9)), List.of(), List.of(), SourceFixtures.NOW);
        PullbackDrop drop = new PullbackDrop(-12, 88, null, 100, IdeaFixtures.TODAY.minusDays(7), IdeaFixtures.TODAY, null, -9);
        return new PullbackCase(new Pullback(stock, PullbackSpan.MONTH, drop, List.of(), null, adjustment, finding, cases, null, null, null), List.of(), null, null, List.of(), List.of(), SourceFixtures.NOW);
    }

    private static Candidate judged(PullbackCase fall) {
        List<Candidate> found = SourceFixtures.find(new FallSource(security -> Optional.of(fall)), SourceFixtures.stock(SourceFixtures.GERMAN, 92, 88));
        return found.isEmpty() ? null : found.getFirst();
    }

    private static SimilarCases similar(double mean, double usual) {
        return new SimilarCases(240, 35, LocalDate.of(2018, 1, 2), LocalDate.of(2026, 1, 2), "Rückgang um 6 bis 12 % in einem Monat",
                List.of(new SimilarCases.Outcome(20, 230, 0.58, mean, mean, -30, usual, 0.54)));
    }

    @Test void fallenWithTheBranchIsAReason() {
        Candidate idea = judged(fall(CauseKind.SECTOR, null, null));
        assertEquals("Gefallen ist die ganze Branche, nicht nur diese Aktie.", idea.reasons().getFirst().text());
        assertEquals(ReasonOrigin.SECTOR, idea.reasons().getFirst().origin());
    }

    @Test void aLastingReasonSpeaksAgainstIt() {
        Candidate idea = judged(fall(CauseKind.GUIDANCE, null, null));
        assertEquals(List.of(), idea.reasons());
        assertEquals("Der Rückgang hat einen bleibenden Grund, Ausblick gesenkt: „Demo AG senkt Ausblick“", idea.objections().getFirst().text());
        assertEquals("Demo-Agentur, 6. März 2026", idea.objections().getFirst().basis());
        assertEquals("https://example.org/r", idea.objections().getFirst().link());
    }

    @Test void aDividendIsNoDiscount() {
        Candidate idea = judged(fall(null, similar(3, 1), new PriceAdjustment(PriceAdjustment.Kind.DIVIDEND, IdeaFixtures.TODAY.minusDays(3), -12, "", true)));
        assertEquals(List.of(), idea.reasons(), "ähnliche Rückgänge sagen dann nichts");
        assertEquals("Der niedrigere Kurs kommt vom Dividendenabschlag und ist kein Rabatt.", idea.objections().getFirst().text());
    }

    @Test void similarFallsCountWhenTheyWereDifferentFromTheUsual() {
        Candidate good = judged(fall(null, similar(3.1, 1.0), null));
        assertEquals("Nach ähnlichen Rückgängen lag der Kurs 20 Handelstage später im Mittel bei +3,1 %, üblich sind +1,0 %.", good.reasons().getFirst().text());
        assertEquals("230 frühere Fälle, Rückgang um 6 bis 12 % in einem Monat", good.reasons().getFirst().basis());
        assertEquals(1, judged(fall(null, similar(-0.4, 1.0), null)).objections().size());
        assertEquals(null, judged(fall(null, similar(1.2, 1.0), null)), "kein Unterschied, kein Wort");
    }

    @Test void onlyFallenSharesAreAskedAbout() {
        List<String> asked = new ArrayList<>();
        FallSource source = new FallSource(security -> {
            asked.add(security.name());
            return Optional.empty();
        });
        assertEquals(List.of(), SourceFixtures.find(source, SourceFixtures.stock(SourceFixtures.GERMAN, 98), SourceFixtures.stock(SourceFixtures.AMERICAN, 92)));
        assertEquals(List.of("Demo US Corp"), asked);
    }

    // ---- hypotheses

    private static Hypothesis thesis(Hypothesis.Direction direction, List<String> sectors, List<Hypothesis.Security> instruments, String horizon, Hypothesis.State state) {
        return new Hypothesis("h-1", 1, "Mehr Geld für Schienen", "Der Staat investiert.", direction, List.of("DE"), sectors, instruments, horizon,
                List.of("Der Haushalt streicht die Mittel."), state, Hypothesis.Origin.MANUAL, Instant.parse("2026-02-01T10:00:00Z"));
    }

    private static final List<Hypothesis.Security> NAMED = List.of(new Hypothesis.Security(SourceFixtures.GERMAN.isin(), "", "Demo"));

    @Test void aShareNamedByAnOpenThesisIsAnIdea() {
        Candidate idea = SourceFixtures.find(new ThesisSource(() -> List.of(thesis(Hypothesis.Direction.RISING, List.of(), NAMED, "6 bis 12 Monate", Hypothesis.State.OPEN))),
                SourceFixtures.stock(SourceFixtures.GERMAN, 100), SourceFixtures.stock(SourceFixtures.AMERICAN, 100)).getFirst();
        assertEquals(Candidate.Role.LEAD, idea.role());
        assertEquals(Horizon.MONTHS, idea.horizon());
        assertEquals("Dafür spricht die These „Mehr Geld für Schienen“.", idea.reasons().getFirst().text());
        assertEquals("Deine These vom 1. Februar", idea.reasons().getFirst().basis());
        assertEquals("Die These ist widerlegt, wenn: Der Haushalt streicht die Mittel.", idea.lapses());
    }

    @Test void aBranchOnlySupportsAndFallingPricesAreAnObjection() {
        Candidate branch = SourceFixtures.find(new ThesisSource(() -> List.of(thesis(Hypothesis.Direction.RISING, List.of("Chemie"), List.of(), "", Hypothesis.State.OPEN))),
                SourceFixtures.stock(SourceFixtures.GERMAN, 100)).getFirst();
        assertEquals(Candidate.Role.SUPPORT, branch.role());
        assertEquals(ReasonOrigin.SECTOR, branch.reasons().getFirst().origin());
        Candidate against = SourceFixtures.find(new ThesisSource(() -> List.of(thesis(Hypothesis.Direction.FALLING, List.of(), NAMED, "", Hypothesis.State.OPEN))),
                SourceFixtures.stock(SourceFixtures.GERMAN, 100)).getFirst();
        assertEquals("Dagegen spricht die These „Mehr Geld für Schienen“.", against.objections().getFirst().text());
        assertEquals(List.of(), SourceFixtures.find(new ThesisSource(() -> List.of(thesis(Hypothesis.Direction.RISING, List.of(), NAMED, "", Hypothesis.State.REFUTED))),
                SourceFixtures.stock(SourceFixtures.GERMAN, 100)), "widerlegt");
    }

    // ---- screener

    @Test void theUsersScreenerSupportsAmericanShares() {
        ScreenerSource source = new ScreenerSource(() -> ScreenerHits.of("Günstig und solide", Set.of("DMU", "DEM1")));
        List<Candidate> found = SourceFixtures.find(source, SourceFixtures.stock(SourceFixtures.GERMAN, 100), SourceFixtures.stock(SourceFixtures.AMERICAN, 100));
        assertEquals(1, found.size());
        assertTrue(found.getFirst().reasons().getFirst().text().contains("„Günstig und solide“"));
    }
}
