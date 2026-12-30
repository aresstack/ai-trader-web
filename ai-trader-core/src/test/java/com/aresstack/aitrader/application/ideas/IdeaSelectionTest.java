package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.RefusedIdea;
import com.aresstack.aitrader.domain.ideas.ScoreLine;
import com.aresstack.aitrader.domain.ideas.TrackRecord;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.d;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.lead;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.support;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which candidates become ideas, which do not, and that both can be explained. */
class IdeaSelectionTest {
    private static final IdeaSecurity SHARE = share("A", "Maschinenbau");
    private static final PriceLevels GOOD = PriceLevels.of(100, 95, 112);

    private IdeaFacts facts = IdeaFacts.none();
    private Function<String, SourceWeight> weights = id -> SourceWeight.FULL;
    private List<IdeaEntry> aside = List.of();
    private Set<String> held = Set.of();

    private IdeaSelection.Context context() {
        return new IdeaSelection.Context(EVENING, IdeaPreferences.of(List.of("demo")), facts, IdeaPlanner.none(), id -> "Quelle " + id, weights,
                aside, held, key -> key.security().key() + "-1");
    }

    private static IdeaStock at(double price) {
        return IdeaStock.of(SHARE, IdeaFixtures.flat(TODAY, 80, price), true, EVENING);
    }

    private IdeaSelection.Decision decide(IdeaStock stock, Candidate... parts) {
        return IdeaSelection.decide(IdeaSelection.drafts(List.of(parts)).get(0), stock, context());
    }

    private void refused(String rule, IdeaSelection.Decision decision) {
        assertNull(decision.idea());
        assertEquals(rule, decision.refused().rule(), decision.refused().reason());
    }

    @Test void twoIndependentReasonsMakeAnIdea() {
        TradeIdea idea = decide(at(100), lead("a", SHARE, 30, GOOD), support("b", SHARE, ReasonOrigin.SECTOR, 10)).idea();

        assertNotNull(idea);
        assertEquals(List.of("a", "b"), idea.sources());
        assertEquals("Grund aus a", idea.summary());
        assertEquals(TODAY, idea.session());
        // 30 from the chart, 10 from the branch, 5 for two independent reasons, 2 for a chance of 2.4 times the risk.
        assertEquals(47, idea.points(), idea.score().toString());
        assertTrue(idea.checks().stream().anyMatch(check -> check.startsWith("Umsatz 50 Mio. €")), idea.checks().toString());
    }

    @Test void reasonsOfTheSameKindCountHalf() {
        List<ScoreLine> score = decide(at(100), lead("a", SHARE, 30, GOOD), support("b", SHARE, ReasonOrigin.CHART, 20),
                support("c", SHARE, ReasonOrigin.COMPANY, 10)).idea().score();

        assertEquals(10, score.stream().filter(line -> line.text().contains("Quelle b")).findFirst().orElseThrow().points());
    }

    @Test void manySignsInOneChartNeverCountForTwice() {
        List<ScoreLine> score = decide(at(100), lead("a", SHARE, 30, GOOD), support("b", SHARE, ReasonOrigin.CHART, 30), support("d", SHARE, ReasonOrigin.CHART, 30),
                support("e", SHARE, ReasonOrigin.CHART, 30), support("c", SHARE, ReasonOrigin.COMPANY, 10)).idea().score();

        assertEquals(List.of(30, 15, 8, 4), score.stream().filter(line -> line.text().startsWith("Chart: ")).map(ScoreLine::points).toList(), score.toString());
        assertTrue(score.toString().contains("(weiterer Grund gleicher Art, zählt ein Viertel)"), score.toString());
    }

    @Test void aSingleReasonNeedsAMeasuredAdvantage() {
        refused("Nur ein Grund", decide(at(100), lead("a", SHARE, 40, GOOD)));

        TrackRecord proven = new TrackRecord(214, 90, 110, 1.4, 0.4, 0.2, 0, 40, LocalDate.of(2020, 1, 2), TODAY, "a");
        Candidate measured = Candidate.lead("a", SHARE, IdeaDirection.RISING, Horizon.WEEKS).levels(GOOD).lapses("x")
                .because(IdeaFixtures.reason("a", ReasonOrigin.CHART, "Grund", 30)).measured(proven).build();
        TradeIdea idea = decide(at(100), measured).idea();

        assertNotNull(idea);
        assertEquals(proven, idea.record());
        assertTrue(idea.score().stream().anyMatch(line -> line.text().startsWith("Gemessen: +1,4 %") && line.points() > 0), idea.score().toString());
    }

    /** A rule can be right about the share and still leave nothing for whoever buys warrants. */
    @Test void whoeverTradesWarrantsHearsThatTheyDidNotPayOff() {
        TrackRecord record = new TrackRecord(214, 90, 110, 1.4, 0.4, 0.2, 0, 40, LocalDate.of(2020, 1, 2), TODAY, "a", new WarrantOutcome(200, -3.6, 41, -6, 38));
        Candidate measured = Candidate.lead("a", SHARE, IdeaDirection.RISING, Horizon.WEEKS).levels(GOOD).lapses("x")
                .because(IdeaFixtures.reason("a", ReasonOrigin.CHART, "Grund", 30)).measured(record).build();

        assertEquals("Für einen Optionsschein reichte die Regel bisher nicht: im Mittel −4 % je Fall. Zeitwert und Spanne kosteten mehr, als die Aktie brachte.",
                decide(at(100), measured).idea().objections().getFirst().text());
        TrackRecord good = new TrackRecord(214, 90, 110, 1.4, 0.4, 0.2, 0, 40, LocalDate.of(2020, 1, 2), TODAY, "a", new WarrantOutcome(200, 6, 48, -6, 38));
        Candidate better = Candidate.lead("a", SHARE, IdeaDirection.RISING, Horizon.WEEKS).levels(GOOD).lapses("x")
                .because(IdeaFixtures.reason("a", ReasonOrigin.CHART, "Grund", 30)).measured(good).build();
        assertTrue(decide(at(100), better).idea().objections().stream().noneMatch(one -> one.text().contains("Optionsschein")));
    }

    @Test void anAdvantageThatChanceExplainsIsNone() {
        TrackRecord lucky = new TrackRecord(40, 20, 22, 1.4, 1.1, 0.2, 0, 12, LocalDate.of(2020, 1, 2), TODAY, "a");
        assertTrue(lucky.enough());
        assertEquals(false, lucky.proven());
        Candidate measured = Candidate.lead("a", SHARE, IdeaDirection.RISING, Horizon.WEEKS).levels(GOOD).lapses("x")
                .because(IdeaFixtures.reason("a", ReasonOrigin.CHART, "Grund", 40)).measured(lucky).build();

        refused("Nur ein Grund", decide(at(100), measured));
    }

    private static Candidate measured(String source, int points, double mean, double error) {
        TrackRecord record = new TrackRecord(214, 40, 60, mean, error, 0.2, 0, 40, LocalDate.of(2020, 1, 2), TODAY, source);
        return Candidate.lead(source, SHARE, IdeaDirection.RISING, Horizon.WEEKS).levels(GOOD).lapses("x")
                .because(IdeaFixtures.reason(source, ReasonOrigin.CHART, "Grund aus " + source, points)).measured(record).build();
    }

    @Test void aRuleThatClearlyLostMoneyProposesNothing() {
        Candidate losing = measured("a", 60, -1.2, 0.4);
        Candidate other = support("b", SHARE, ReasonOrigin.SECTOR, 20);

        IdeaSelection.Decision decision = decide(at(100), losing, other);
        refused("Hat bisher Geld gekostet", decision);
        assertEquals("Quelle a: in 214 früheren Fällen im Mittel −1,2 % nach Kosten", decision.refused().reason());

        assertEquals(List.of("c", "a", "b"), decide(at(100), losing, other, lead("c", SHARE, 20, GOOD)).idea().sources(), "another rule may still carry it");

        weights = id -> id.equals("a") ? new SourceWeight(1, "von dir", true) : SourceWeight.FULL;
        TradeIdea wanted = decide(at(100), losing, other).idea();
        assertNotNull(wanted, "the user insists on this source");
        assertEquals("Für sich allein hat die Regel bisher nichts gebracht: im Mittel −1,2 % je Fall nach Kosten.", wanted.objections().getFirst().text());
    }

    @Test void aLossThatChanceExplainsOnlyCostsPoints() {
        Candidate unlucky = measured("a", 30, -0.4, 1.0);
        Candidate other = support("b", SHARE, ReasonOrigin.SECTOR, 20);

        TradeIdea idea = decide(at(100), unlucky, other).idea();
        assertNotNull(idea);
        assertTrue(idea.score().stream().anyMatch(line -> line.text().startsWith("Gemessen: −0,4 %") && line.points() < 0), idea.score().toString());
        assertTrue(idea.objections().getFirst().text().startsWith("Für sich allein hat die Regel bisher nichts gebracht"), idea.objections().toString());
    }

    @Test void somethingAlwaysSpeaksAgainstAnIdea() {
        assertEquals(List.of("Ob solche Ideen aufgehen, ist an früheren Kursen nicht gemessen."),
                decide(at(100), lead("a", SHARE, 30, GOOD), support("b", SHARE, ReasonOrigin.SECTOR, 15)).idea().objections().stream().map(IdeaReason::text).toList());
        assertEquals("72 % der früheren Fälle endeten mit Verlust.", decide(at(100), measured("a", 40, 1.4, 0.4)).idea().objections().getLast().text());
    }

    @Test void hardExclusions() {
        Candidate good = lead("a", SHARE, 30, GOOD);
        Candidate other = support("b", SHARE, ReasonOrigin.SECTOR, 15);

        List<DailyBar> hardlyTraded = IdeaFixtures.flat(TODAY, 80, 100).stream()
                .map(bar -> new DailyBar(bar.session(), bar.open(), bar.high(), bar.low(), bar.close(), d(3_000))).toList();
        refused("Zu wenig gehandelt", decide(IdeaStock.of(SHARE, hardlyTraded, true, EVENING), good, other));
        // A foreign venue's volume says nothing; it is stated as unknown instead of excluded.
        assertNotNull(decide(IdeaStock.of(SHARE, hardlyTraded, false, EVENING), good, other).idea());

        refused("Pennystock", decide(at(1.5), good, other));
        refused("Zu kurze Kursgeschichte", decide(IdeaStock.of(SHARE, IdeaFixtures.flat(TODAY, 20, 100), true, EVENING), good, other));
        held = Set.of(SHARE.key());
        refused("Schon im Depot", decide(at(100), good, other));
    }

    @Test void aStopTheNextOrdinaryDayWouldReachExcludes() {
        // An ordinary day of this share goes one percent up and down; the price has come within half a percent of the stop.
        IdeaSelection.Decision decision = decide(at(100), lead("a", SHARE, 40, PriceLevels.of(100, 99.5, 112)), support("b", SHARE, ReasonOrigin.SECTOR, 10));
        refused("Zu nah am Stopp", decision);
        assertEquals("Bis zum Stopp von 99,50 € sind es nur 0,5 %, an einem üblichen Tag bewegt sich der Kurs um 1,0 %", decision.refused().reason());

        assertNotNull(decide(at(100), lead("a", SHARE, 40, PriceLevels.of(100, 98.9, 112)), support("b", SHARE, ReasonOrigin.SECTOR, 10)).idea());
    }

    @Test void aQuarterlyReportWithinTwoTradingDaysExcludes() {
        // Tuesday evening; Thursday is two trading days away, Friday three.
        facts = reports(LocalDate.of(2026, 3, 12));
        refused("Zahlen stehen bevor", decide(at(100), lead("a", SHARE, 30, GOOD), support("b", SHARE, ReasonOrigin.SECTOR, 15)));

        facts = reports(LocalDate.of(2026, 3, 13));
        TradeIdea idea = decide(at(100), lead("a", SHARE, 30, GOOD), support("b", SHARE, ReasonOrigin.SECTOR, 15)).idea();
        assertNotNull(idea);
        assertEquals(1, idea.dates().size());
        assertTrue(idea.objections().get(0).text().startsWith("Quartalszahlen in 3 Tagen"), idea.objections().toString());
    }

    private static IdeaFacts reports(LocalDate day) {
        return new IdeaFacts() {
            @Override public Dates dates(IdeaSecurity security, LocalDate from, LocalDate to) {
                return new Dates(List.of(new IdeaDate(day, "Quartalszahlen", true)), day);
            }
        };
    }

    @Test void theQuoteDecidesAboutPriceAndSpread() {
        Candidate good = lead("a", SHARE, 30, GOOD);
        Candidate other = support("b", SHARE, ReasonOrigin.SECTOR, 15);

        facts = quote(99.9, 98.9, 100.4);
        refused("Spanne zu groß", decide(at(100), good, other));

        facts = quote(99, 98.95, 99.05);
        assertEquals(0, decide(at(100), good, other).idea().levels().entry().compareTo(d(99)), "entry is what it costs now");

        facts = quote(94, 93.99, 94.01);
        refused("Schon vorbei", decide(at(100), good, other));
    }

    private static IdeaFacts quote(double last, double bid, double ask) {
        return new IdeaFacts() {
            @Override public Optional<Quote> quote(IdeaSecurity security) {
                return Optional.of(new Quote(d(last), d(bid), d(ask), "Xetra", EVENING));
            }
        };
    }

    @Test void aGoodReasonAtABadPriceIsWatched() {
        // From 101.5 the chance is 1.6 times the risk; at 100.67 it would be twice.
        IdeaSelection.Decision decision = decide(at(101.5), lead("a", SHARE, 30, GOOD), support("b", SHARE, ReasonOrigin.SECTOR, 15));

        refused("Chance zu klein", decision);
        assertNotNull(decision.watch());
        assertEquals(0, decision.watch().mark().compareTo(d(100.67)));
        assertEquals("interessant, wenn sie auf 100,67 € zurückkommt", IdeaText.condition(decision.watch()));
        assertEquals(2, decision.watch().levels().ratio(), 0.01);
    }

    @Test void whatWaitsForACloseIsWatched() {
        Candidate waiting = Candidate.watch("a", SHARE, IdeaDirection.RISING, Horizon.WEEKS, new Candidate.Condition(true, d(103), true))
                .because(IdeaFixtures.reason("a", ReasonOrigin.CHART, "Seit Wochen unter 103", 20)).build();

        IdeaSelection.Decision decision = decide(at(100), waiting);

        refused("Noch nicht so weit", decision);
        assertEquals("interessant, wenn sie über 103,00 € schließt", IdeaText.condition(decision.watch()));
        assertEquals(3, decision.watch().distancePercent(), 0.001);
        assertNull(decide(at(104), waiting).watch(), "the condition is met already");
    }

    @Test void whatTheUserPutAsideMakesSimilarIdeasRarer() {
        Candidate good = lead("a", SHARE, 30, GOOD);
        Candidate other = support("b", SHARE, ReasonOrigin.SECTOR, 10);
        assertNotNull(decide(at(100), good, other).idea());

        IdeaSecurity neighbour = share("B", "Maschinenbau");
        aside = List.of(IdeaEntry.open(IdeaFixtures.idea("old", neighbour, EVENING, TODAY, Horizon.WEEKS)).aside(Dislike.SECTOR, EVENING));
        refused("Zu wenig spricht dafür", decide(at(100), good, other));

        aside = List.of(IdeaEntry.open(IdeaFixtures.idea("old", neighbour, EVENING, TODAY, Horizon.WEEKS)).aside(Dislike.NOT_NOW, EVENING));
        assertNotNull(decide(at(100), good, other).idea(), "only that one idea was meant");

        aside = List.of(IdeaEntry.open(IdeaFixtures.idea("old", SHARE, EVENING, TODAY, Horizon.WEEKS)).aside(Dislike.COMPANY, EVENING));
        refused("Von dir ausgeblendet", decide(at(100), good, other));
    }

    @Test void aSourceThatIsSwitchedOffDoesNotSpeak() {
        weights = id -> id.equals("a") ? new SourceWeight(0, "aus", true) : SourceWeight.FULL;

        IdeaSelection.Decision decision = decide(at(100), lead("a", SHARE, 30, GOOD), support("b", SHARE, ReasonOrigin.SECTOR, 15));

        assertNull(decision.idea());
    }

    @Test void whatIsOnShowGivesWayOnlyToSomethingClearlyBetter() {
        TradeIdea first = decide(at(100), lead("a", SHARE, 30, GOOD), support("b", SHARE, ReasonOrigin.SECTOR, 10)).idea();
        IdeaEntry shown = IdeaEntry.open(first);

        assertEquals(first.points() + 10, IdeaSelection.Contender.standing(shown, true).points());
        IdeaOutcome later = new IdeaOutcome(IdeaOutcome.State.OPEN, TODAY, first.levels().entry(), 0, -0.5, null, 5);
        assertEquals(first.points(), IdeaSelection.Contender.standing(shown.with(later), true).points(), "the lead is gone when nobody can follow it any more");
        assertEquals(first.points(), IdeaSelection.Contender.standing(shown, false).points(), "what nobody has in front of them needs none");
    }

    @Test void atMostFiveAndTwoPerBranch() {
        List<IdeaSelection.Contender> contenders = new ArrayList<>();
        String[] sectors = {"Chemie", "Chemie", "Chemie", "Software", "Software", "Handel", "Bau"};
        for (int i = 0; i < sectors.length; i++) {
            TradeIdea idea = IdeaFixtures.idea("i" + i, share(String.valueOf((char) ('A' + i)), sectors[i]), EVENING, TODAY, Horizon.WEEKS);
            contenders.add(new IdeaSelection.Contender(IdeaEntry.open(idea), 90 - i, true));
        }

        List<IdeaSelection.Contender> chosen = IdeaSelection.choose(contenders);

        assertEquals(List.of("i0", "i1", "i3", "i4", "i5"), ids(chosen), "the third chemical share gives way to another branch");
        assertEquals(List.of("i2", "i6"), ids(IdeaSelection.outdone(contenders, chosen)), "nothing that was good enough is lost");
    }

    private static List<String> ids(List<IdeaSelection.Contender> contenders) {
        return contenders.stream().map(one -> one.entry().idea().id()).toList();
    }

    @Test void aGoodIdeaWithoutAPlaceLearnsWhatTookIt() {
        List<IdeaSelection.Contender> contenders = new ArrayList<>();
        String[] sectors = {"Chemie", "Chemie", "Software", "Handel", "Bau"};
        for (int i = 0; i < sectors.length; i++) contenders.add(IdeaSelection.Contender.standing(ranked(String.valueOf((char) ('A' + i)), sectors[i], 80 - i), true));
        List<IdeaSelection.Contender> chosen = IdeaSelection.choose(contenders);

        assertEquals("75 Punkte, die fünf unter „Kaufen“ haben mindestens 76", outdone(ranked("F", "Bau", 75), chosen).reason());
        assertEquals("79 Punkte, eine von denen unter „Kaufen“ weicht aber nur einer deutlich besseren", outdone(ranked("F", "Bau", 79), chosen).reason());
        assertEquals("95 Punkte, aus der Branche Chemie stehen aber schon zwei unter „Kaufen“", outdone(ranked("F", "Chemie", 95), chosen).reason());
        assertEquals("70 Punkte, aus der Branche Chemie stehen aber schon zwei unter „Kaufen“", outdone(ranked("F", "Chemie", 70), chosen.subList(0, 2)).reason(),
                "there is a place left, though not for a third of this branch");

        assertEquals("", outdone(ranked("F", "Bau", 75), chosen).idea(), "it was never written down");
        IdeaEntry older = ranked("F", "Bau", 75);
        assertEquals(older.idea().id(), IdeaSelection.outdone(IdeaSelection.Contender.standing(older, false), chosen).idea());
    }

    private static RefusedIdea outdone(IdeaEntry entry, List<IdeaSelection.Contender> chosen) {
        return IdeaSelection.outdone(IdeaSelection.Contender.fresh(entry.idea()), chosen);
    }

    private static IdeaEntry ranked(String letter, String sector, int points) {
        TradeIdea idea = IdeaFixtures.idea("idea-" + letter, share(letter, sector), EVENING, TODAY, Horizon.WEEKS);
        return IdeaEntry.open(new TradeIdea(idea.id(), idea.security(), idea.horizon(), idea.createdAt(), idea.session(), idea.close(), idea.levels(), idea.summary(), idea.reasons(),
                idea.objections(), idea.lapses(), idea.dates(), idea.record(), idea.sources(), idea.author(), List.of(new ScoreLine("Chart", points)), idea.checks()));
    }
}
