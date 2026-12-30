package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.finder.ComparisonText.Side;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is said about products beside each other. */
class ComparisonTextTest {
    private static Side side(String name, String target, String quiet, String bad) {
        return new Side(name, AnswerFixtures.results(target, quiet, bad, Fit.SUITABLE));
    }

    @Test void itSaysWhoGainsMostAndWhoLosesLeast() {
        assertEquals(List.of("Kommt es wie erwartet, bringt „Call 130“ am meisten: +812 €.", "Kommt es anders, verliert „Discount-Call 120–140“ am wenigsten: −95 €."),
                ComparisonText.of(List.of(side("Call 130", "812", "-180", "-240"), side("Discount-Call 120–140", "310", "-20", "-95")), null));
    }

    @Test void oneThatIsAheadInBothCasesIsNamedOnce() {
        List<String> said = ComparisonText.of(List.of(side("A", "500", "-50", "-100"), side("B", "300", "-20", "-200")), null);
        assertEquals(List.of("„A“ ist in beiden Fällen vorn: +500 €, wenn es wie erwartet kommt, und −100 €, wenn nicht."), said);
    }

    @Test void aProductThatIsWorseWhateverHappensIsNoChoice() {
        List<String> said = ComparisonText.of(List.of(side("A", "500", "-50", "-100"), side("B", "300", "-80", "-200")), null);
        assertEquals("„B“ ist in jedem Fall schlechter als „A“.", said.getLast());
        // A few euros less are no reason to say so.
        assertEquals(1, ComparisonText.of(List.of(side("A", "500", "-50", "-100"), side("B", "490", "-55", "-105")), null).size());
        assertEquals("„B“ ist in jedem Fall schlechter als die Aktie selbst.",
                ComparisonText.of(List.of(side("A", "500", "-50", "-100"), side("B", "30", "-80", "-90")), side("die Aktie selbst", "60", "0", "-60")).getLast());
    }

    @Test void theOneThatEarnsWhileNothingHappensIsWorthASentence() {
        List<String> said = ComparisonText.of(List.of(side("Call", "500", "-150", "-200"), side("Discount", "90", "60", "-80")), null);
        assertEquals("Passiert nichts, gewinnt nur „Discount“: +60 €.", said.getLast());
        assertTrue(ComparisonText.of(List.of(side("Bonus", "100", "40", "-150"), side("Discount", "90", "60", "-80")), null).stream().noneMatch(text -> text.startsWith("Passiert nichts")));
    }

    @Test void whatDoesNotFitIsOnlyComparedWhileNothingElseIsThere() {
        Side huge = new Side("Zu groß", AnswerFixtures.results("9000", "-900", "-2000", Fit.TOO_LARGE));
        assertTrue(ComparisonText.of(List.of(huge, side("A", "500", "-50", "-100"), side("B", "300", "-20", "-60")), null).getFirst().contains("„A“"));
        assertTrue(ComparisonText.of(List.of(huge, side("A", "500", "-50", "-100")), null).getFirst().contains("„Zu groß“"));
    }

    @Test void withoutAGainItSaysSoAndASingleProductIsNoComparison() {
        assertEquals("Auch wenn es wie erwartet kommt, bringt keines einen Gewinn.",
                ComparisonText.of(List.of(side("A", "-5", "-50", "-100"), side("B", "-10", "-20", "-60")), null).getFirst());
        assertTrue(ComparisonText.of(List.of(side("A", "500", "-50", "-100")), null).isEmpty());
        assertEquals("Kommt es anders, gewinnt „B“ trotzdem noch +20 €.", ComparisonText.of(List.of(side("A", "500", "-50", "-100"), side("B", "80", "50", "20")), null).get(1));
    }
}
