package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.domain.finder.ProductRules.Rule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.aresstack.aitrader.domain.replay.Courses.MOMENT;
import static com.aresstack.aitrader.domain.replay.Courses.closing;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Choosing between three warrants: what a buyer can know, which rule each one breaks, and what became of them. */
class ReplayOfferTest {
    private static final ReplayCosts FREE = new ReplayCosts(1_000, 0, 0, 0, 0);
    private static final int PLANNED = 20;
    private static final ReplayOffer FITS = new ReplayOffer("b", 99, 65, 1.1, 0.01, 0.5);

    /** The fitting warrant as B, beside it a short one as A and one far away from the price as C. */
    private static ReplaySession asked(double... closes) {
        return asked(new ReplayOffer("a", 99, 22, 1.1, 0.01, 0.5), new ReplayOffer("c", 106, 65, 1.1, 0.01, 0.5), closes);
    }

    private static ReplaySession asked(ReplayOffer first, ReplayOffer last, double... closes) {
        return new ReplaySession(ReplayCase.warrants(closing(closes), MOMENT, PLANNED, List.of(first, FITS, last), "b"), FREE);
    }

    private static Rule flaw(ReplayOffer other) {
        CourseFigures figures = CourseFigures.of(closing(50).bars());
        List<SeenWarrant> list = List.of(FITS.seen(figures, MOMENT), FITS.seen(figures, MOMENT), other.seen(figures, MOMENT));
        assertEquals(List.of(), list.get(0).broken(PLANNED, list), "the one it is compared with keeps every rule");
        List<Rule> broken = list.get(2).broken(PLANNED, list);
        return broken.isEmpty() ? null : broken.get(0);
    }

    @Test void theListShowsWhatABuyerCanKnow() {
        ReplaySnapshot seen = asked(51).snapshot();
        assertEquals("Du setzt auf steigende Kurse, etwa vier Wochen lang. Welcher Schein passt?", seen.question());
        assertEquals(List.of("a", "b", "c"), seen.choices().stream().map(ReplayChoice::id).toList());
        assertEquals(PLANNED, seen.days());
        SeenWarrant warrant = seen.offers().get(1);
        assertEquals("B", warrant.name());
        assertEquals(13, warrant.weeks());
        assertTrue(warrant.ask() - warrant.bid() >= 0.01 - 1e-9 && warrant.spread() < 3, "the spread " + warrant);
        assertTrue(warrant.delta() > 0.5 && warrant.delta() < 0.7 && warrant.omega() > 5, warrant.toString());
        assertEquals(13.2, warrant.fluctuation(), 1e-9, "the least fluctuation there is and what the issuer adds");
    }

    @Test void everyRuleOfThumbCanBeBroken() {
        assertNull(flaw(new ReplayOffer("c", 99, 60, 1.05, 0.012, 0.5)));
        assertEquals(Rule.TERM, flaw(new ReplayOffer("c", 99, 59, 1.1, 0.01, 0.5)), "less than three times as long as it is held");
        assertEquals(Rule.DELTA, flaw(new ReplayOffer("c", 104, 65, 1.1, 0.01, 0.5)));
        assertEquals(Rule.DELTA, flaw(new ReplayOffer("c", 90, 65, 1.1, 0.01, 0.5)), "nearly the share itself");
        assertEquals(Rule.VOLATILITY, flaw(new ReplayOffer("c", 99, 65, 1.6, 0.01, 0.5)));
        assertEquals(Rule.SPREAD, flaw(new ReplayOffer("c", 99, 65, 1.1, 0.07, 0.5)));
        assertEquals(Rule.PRICE, flaw(new ReplayOffer("c", 99, 65, 1.1, 0.0, 0.12)));
    }

    @Test void beforeTheChoiceNothingTellsWhichOneFits() {
        ReplaySession session = asked(51, 55), other = asked(49, 30);
        assertNull(session.snapshot().reveal());
        assertEquals(session.snapshot().offers(), other.snapshot().offers(), "what comes later changes nothing in the list");
        session.buy();
        session.skip();
        session.sell();
        assertFalse(session.next(), "time waits for the choice");
        session.answer("d");
        assertEquals(ReplaySession.Phase.ASKING, session.phase());
        assertEquals(0, session.snapshot().today());
    }

    @Test void theChosenOneIsHeldToTheLastDay() {
        ReplaySession session = asked(51, 52, 53);
        session.answer("b");
        ReplaySnapshot seen = session.snapshot();
        ReplayResult result = seen.reveal().result();
        assertTrue(seen.over());
        assertEquals(PLANNED, seen.today());
        assertEquals(ReplayResult.Ending.LAST_DAY, result.ending());
        assertTrue(result.right() && result.broken() == null);
        assertEquals("Gut gewählt", seen.reveal().verdict());
        assertEquals(6, (result.exit() / result.entry() - 1) * 100, 1e-9, "the prices are those of the share");
        assertTrue(result.percent() > 30, "the warrant made many times as much: " + result.percent());
        assertEquals(result.percent(), result.held(), 1e-9, "it is the one that fits");
        assertEquals(seen.reveal().offer("b").orElseThrow().percent(), result.percent(), 1e-9);
        assertEquals(seen.reveal().offers().stream().mapToDouble(OfferCourse::percent).average().orElseThrow(), result.chance(), 1e-9);
        assertEquals(1 / 3.0, result.chanceRight(), 1e-9);
        assertEquals(result.percent() * 10, seen.stake().euros(result.percent()), 1e-9);
        assertNull(seen.reveal().warrant(), "there is no share to compare a warrant with");
        assertEquals(PLANNED + 1, seen.reveal().offers().get(0).percents().size());
    }

    @Test void theOneThatFitsIsRightWhateverBecameOfIt() {
        ReplaySession lucky = asked(54, 60, 65);
        lucky.answer("c");
        ReplayReveal reveal = lucky.reveal();
        assertTrue(reveal.result().percent() > reveal.result().held(), "the bet made more this time");
        assertFalse(reveal.result().right());
        assertEquals(Rule.DELTA, reveal.result().broken());
        assertEquals("Glück gehabt, B passte besser", reveal.verdict());
        assertTrue(reveal.remarks().get(1).startsWith("Die Aktie stieg um 30 %, diesmal reichte das für +"), reveal.remarks().get(1));

        ReplaySession careful = asked(54, 60, 65);
        careful.answer("b");
        assertTrue(careful.reveal().result().right());
        assertTrue(careful.reveal().remarks().get(1).endsWith("Nach den Regeln war er trotzdem die riskantere Wahl."), careful.reveal().remarks().get(1));

        ReplaySession falling = asked(49, 47, 45);
        falling.answer("b");
        assertTrue(falling.reveal().result().percent() < -50 && falling.reveal().result().right());
        assertEquals("Die Aktie fiel um 10 %, da hilft auch der beste Schein nicht; die beiden anderen verloren noch mehr.", falling.reveal().remarks().get(1));
    }

    @Test void aShareThatStandsStillCostsTheShortOneMost() {
        ReplaySession session = asked(50);
        session.answer("a");
        ReplayReveal reveal = session.reveal();
        assertEquals("B hätte besser gepasst", reveal.verdict());
        assertTrue(reveal.offer("a").orElseThrow().percent() < reveal.offer("b").orElseThrow().percent() - 10, reveal.offers().toString());
        assertEquals("Für etwa vier Wochen braucht ein Schein mindestens 12 Wochen, A hatte nur noch 4: Gegen Ende schmilzt der Zeitwert am schnellsten.",
                reveal.remarks().get(0));
        assertTrue(reveal.remarks().get(1).startsWith("Die Aktie kam nicht vom Fleck (0,0 %), dein Schein verlor "), reveal.remarks().get(1));
        List<Double> days = reveal.offer("a").orElseThrow().percents();
        for (int i = 1; i < days.size(); i++) assertTrue(days.get(i) <= days.get(i - 1) + 1e-9, "it only melts, day " + i);
    }

    @Test void theSpreadIsGoneAtOnceAndMoreThanEverythingIsNeverLost() {
        ReplaySession session = asked(new ReplayOffer("a", 99, 22, 1.1, 0.09, 0.5), new ReplayOffer("c", 106, 65, 1.1, 0.01, 0.5), 50, 48, 46, 44, 42, 40);
        double spread = session.snapshot().offers().get(0).spread();
        session.answer("a");
        List<Double> days = session.reveal().offer("a").orElseThrow().percents();
        assertTrue(spread > 8, "a wide one: " + spread);
        assertEquals(-spread, days.get(0), 1e-9);
        assertEquals(-100, days.get(days.size() - 1), 1e-9);
    }

    @Test void anIssuerWhoAsksTooMuchPaysLessWhenHeBuysItBack() {
        ReplayOffer usual = new ReplayOffer("a", 99, 65, 1.1, 0, 0.5), dear = new ReplayOffer("c", 99, 65, 1.65, 0, 0.5);
        CourseFigures figures = CourseFigures.of(closing(50).bars());
        List<Double> one = usual.percents(figures, MOMENT, MOMENT + PLANNED, FREE), other = dear.percents(figures, MOMENT, MOMENT + PLANNED, FREE);
        assertTrue(other.get(PLANNED) < one.get(PLANNED) - 5, one.get(PLANNED) + " and " + other.get(PLANNED));
    }
}
