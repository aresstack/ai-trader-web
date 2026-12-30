package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.evidence.EvidenceStatus.State;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a measurement of past prices makes the ideas be worked out anew. */
class MeasuredTest {
    private static final LocalDate FRIDAY = LocalDate.of(2026, 2, 27), MONDAY = LocalDate.of(2026, 3, 2);
    private final IdeasDesk.Measured measured = new IdeasDesk.Measured();

    private static EvidenceStatus status(State state, int securities, LocalDate day) {
        return new EvidenceStatus(state, 0, 0, securities, day, Instant.parse("2026-03-02T11:30:00Z"), "");
    }

    private static HistoryKeeper.Update update(Set<String> newDays, Set<String> earlier) {
        return new HistoryKeeper.Update("demo", newDays, earlier, Set.of(), Set.of());
    }

    @Test void theSameResultsAreNewsOnlyOnce() {
        assertFalse(measured.news(status(State.MEASURING, 0, null)));
        assertTrue(measured.news(status(State.READY, 8, FRIDAY)));
        assertFalse(measured.news(status(State.READY, 8, FRIDAY)));
        assertTrue(measured.news(status(State.READY, 9, FRIDAY)), "another share");
        assertTrue(measured.news(status(State.READY, 9, MONDAY)), "another day");
    }

    @Test void aNewDayOfAnyShareCountsAtOnce() {
        measured.news(status(State.READY, 8, MONDAY));
        measured.arrived(update(Set.of("XX1"), Set.of()));

        assertTrue(measured.expected(status(State.MEASURING, 8, MONDAY)));
        assertTrue(measured.news(status(State.READY, 8, MONDAY)));
        assertFalse(measured.expected(status(State.MEASURING, 8, MONDAY)));
    }

    @Test void furtherYearsCountWhenHalfOfTheSharesHaveGotSome() {
        measured.news(status(State.READY, 8, FRIDAY));
        measured.arrived(update(Set.of(), Set.of("XX1", "XX2", "XX3")));
        assertFalse(measured.expected(status(State.MEASURING, 8, FRIDAY)), "the list says nothing of a change that will not come");
        assertFalse(measured.news(status(State.READY, 8, FRIDAY)));

        measured.arrived(update(Set.of(), Set.of("XX3", "XX4")));
        assertTrue(measured.expected(status(State.MEASURING, 8, FRIDAY)));
        assertTrue(measured.news(status(State.READY, 8, FRIDAY)));
        assertFalse(measured.news(status(State.READY, 8, FRIDAY)));
    }
}
