package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.d;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.idea;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdeaResultsTest {
    private static IdeaEntry ended(String id, IdeaOutcome.State state, LocalDate day, double afterCosts, Double market) {
        return IdeaEntry.open(idea(id, share("A", "Chemie"), EVENING, TODAY, Horizon.WEEKS))
                .with(new IdeaOutcome(state, day, d(100 + afterCosts), afterCosts + 0.5, afterCosts, market, 8));
    }

    @Test void theCourseAddsUpTheEndedIdeasDayByDay() {
        LocalDate first = TODAY.plusDays(3), later = TODAY.plusDays(9);
        List<IdeaResults.Point> course = IdeaResults.course(List.of(
                ended("c", IdeaOutcome.State.STOP, later, -5.5, 1.0),
                IdeaEntry.open(idea("open", share("B", "Chemie"), EVENING, TODAY, Horizon.WEEKS)),
                ended("a", IdeaOutcome.State.TARGET, first, 11.5, 2.0),
                ended("b", IdeaOutcome.State.EXPIRED, first, 0.5, -0.5)));

        assertEquals(List.of(new IdeaResults.Point(first, 12.0, 1.5), new IdeaResults.Point(later, 6.5, 2.5)), course);
    }

    @Test void withoutAnyComparisonTheMarketHasNoCourse() {
        List<IdeaResults.Point> course = IdeaResults.course(List.of(ended("a", IdeaOutcome.State.TARGET, TODAY.plusDays(3), 11.5, null)));
        assertEquals(1, course.size());
        assertTrue(Double.isNaN(course.getFirst().market()));
        assertEquals(List.of(), IdeaResults.course(List.of(IdeaEntry.open(idea("open", share("B", "Chemie"), EVENING, TODAY, Horizon.WEEKS)))), "nothing has ended yet");
    }
}
