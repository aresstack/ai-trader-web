package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.evidence.EvidenceStatus.State;
import com.aresstack.aitrader.application.ideas.sources.SignalSource;
import com.aresstack.aitrader.application.research.history.HistoryKeeper;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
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

    /** @param shares those that gave a signal on the last day */
    private boolean ready(LocalDate day, long cases, String... shares) {
        Set<SignalDay> signals = new LinkedHashSet<>();
        for (String share : shares) signals.add(new SignalDay(share, "", Situation.Market.GERMANY, "candle/hammer", day));
        return measured.news(status(State.READY, 8, day), () -> new SignalSource.Reading(cases, signals));
    }

    private static HistoryKeeper.Update update(Set<String> newDays, Set<String> earlier) {
        return new HistoryKeeper.Update("demo", newDays, earlier, Set.of(), Set.of());
    }

    @Test void theSameResultsAreNewsOnlyOnce() {
        assertFalse(measured.news(status(State.MEASURING, 0, null), () -> {
            throw new AssertionError("nothing is read before it is ready");
        }));
        assertTrue(ready(FRIDAY, 1000, "XX1"));
        assertFalse(ready(FRIDAY, 1000, "XX1"));
        assertTrue(ready(FRIDAY, 1000, "XX1", "XX2"), "another signal");
        assertTrue(ready(MONDAY, 1010, "XX1", "XX2"), "of another day");
        assertTrue(ready(MONDAY, 1010, "XX1"), "gone again");
    }

    /** Further years arrive while the first ones are being measured; whether they are in the results is seen in the results. */
    @Test void furtherYearsCountWhenThereAreHalfAsManyCasesAgain() {
        ready(FRIDAY, 1000, "XX1");
        assertFalse(ready(FRIDAY, 1499, "XX1"));
        assertTrue(ready(FRIDAY, 1500, "XX1"));
        assertFalse(ready(FRIDAY, 1500, "XX1"));
        assertTrue(ready(FRIDAY, 9000, "XX1"));
    }

    @Test void aNewDayOfAnyShareIsExpectedToBeNews() {
        ready(MONDAY, 1000, "XX1");
        assertFalse(measured.expected(status(State.MEASURING, 8, MONDAY)));
        measured.arrived(update(Set.of("XX1"), Set.of()));
        assertTrue(measured.expected(status(State.MEASURING, 8, MONDAY)));
        assertFalse(measured.expected(status(State.READY, 8, MONDAY)));
        assertTrue(measured.expected(status(State.MEASURING, 9, MONDAY)), "another share");

        assertFalse(ready(MONDAY, 1001, "XX1"), "measured, and nothing in it that matters");
        assertFalse(measured.expected(status(State.MEASURING, 8, MONDAY)));
    }

    @Test void furtherYearsAreExpectedToBeNewsWhenHalfOfTheSharesHaveGotSome() {
        ready(FRIDAY, 1000, "XX1");
        measured.arrived(update(Set.of(), Set.of("XX1", "XX2", "XX3")));
        assertFalse(measured.expected(status(State.MEASURING, 8, FRIDAY)), "the list says nothing of a change that will not come");
        assertFalse(ready(FRIDAY, 1300, "XX1"));

        measured.arrived(update(Set.of(), Set.of("XX3", "XX4")));
        assertTrue(measured.expected(status(State.MEASURING, 8, FRIDAY)));
        assertTrue(ready(FRIDAY, 1800, "XX1"));
        assertFalse(measured.expected(status(State.MEASURING, 8, FRIDAY)));
    }
}
