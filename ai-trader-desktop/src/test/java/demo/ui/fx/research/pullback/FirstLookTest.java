package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static demo.ui.fx.research.pullback.Falls.fall;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What stands in the detail as long as nobody has picked anything. */
class FirstLookTest {
    private static final Duration SOON = Duration.ofSeconds(4), LATER = Duration.ofMinutes(5);
    private final Pullback halden = fall("Halden Micro", -8), cedar = fall("Cedar Foods", -5), brook = fall("Brook Utilities", -1.2);
    private final FirstLook look = new FirstLook();

    private static PullbackList list(PullbackUniverse universe, PullbackList.State state, LocalDate day, Pullback... rows) {
        return new PullbackList(universe, PullbackSpan.TODAY, List.of(rows), rows.length, new PullbackList.Progress(state, 60, rows.length, 0, 0, ""), "", null, day, Falls.EVENING);
    }

    private static PullbackList loading(Pullback... rows) {
        return list(PullbackUniverse.USA, PullbackList.State.LOADING, Falls.MONDAY, rows);
    }

    private static PullbackList ready(Pullback... rows) {
        return list(PullbackUniverse.USA, PullbackList.State.READY, Falls.MONDAY, rows);
    }

    /** What the window turns to this long after it was opened. */
    private Optional<String> next(PullbackList list, Duration after) {
        return look.next(list, list.rows(), "", after.toNanos()).map(row -> row.stock().name());
    }

    @Test void whatWasChosenFromTheFirstPricesGivesWayToTheOneThatComesFirstInTheEnd() {
        assertEquals(Optional.of("Cedar Foods"), next(loading(cedar), Duration.ZERO));
        assertEquals(Optional.empty(), next(loading(halden, cedar), Duration.ofSeconds(1)), "it does not change with every price that comes in");
        assertEquals(Optional.of("Halden Micro"), next(ready(halden, cedar), SOON));
        assertEquals(Optional.empty(), next(ready(cedar, brook), LATER), "from now on it stays, whatever the prices do");
    }

    @Test void whoeverReadsForAWhileKeepsWhatIsWorthReading() {
        next(loading(cedar), Duration.ZERO);
        assertEquals(Optional.empty(), next(ready(halden, cedar), LATER));
        assertEquals(Optional.empty(), next(ready(halden, cedar), LATER), "that was the last question");
    }

    @Test void aFallThatIsHardlyOneGivesWayEvenThen() {
        assertEquals(Optional.of("Brook Utilities"), next(loading(brook), Duration.ZERO));
        assertEquals(Optional.of("Halden Micro"), next(ready(halden, cedar, brook), LATER));
    }

    @Test void nothingIsChosenForTheUserOnceHeHasDecided() {
        assertTrue(look.open(loading(brook)));
        next(loading(brook), Duration.ZERO);
        look.decided();
        assertEquals(Optional.empty(), next(ready(halden, brook), SOON));
        PullbackList germany = list(PullbackUniverse.GERMANY, PullbackList.State.READY, Falls.MONDAY, cedar);
        assertFalse(look.open(germany), "not in another market either");
        assertEquals(Optional.empty(), next(germany, SOON));
    }

    @Test void anotherMarketIsANewChoice() {
        next(ready(halden, cedar), Duration.ZERO);
        PullbackList germany = list(PullbackUniverse.GERMANY, PullbackList.State.READY, Falls.MONDAY, brook);
        assertTrue(look.open(germany));
        assertEquals(Optional.of("Brook Utilities"), next(germany, LATER));
        assertFalse(look.open(germany));
    }

    @Test void onTheNextDayAnOldFallGivesWayAndOneThatGoesOnFallingStays() {
        LocalDate tuesday = Falls.MONDAY.plusDays(1);
        next(ready(halden, cedar), Duration.ZERO);
        assertEquals(Optional.empty(), next(list(PullbackUniverse.USA, PullbackList.State.READY, tuesday, cedar, fall("Halden Micro", -3)), LATER));
        assertEquals(Optional.of("Cedar Foods"), next(list(PullbackUniverse.USA, PullbackList.State.READY, tuesday.plusDays(1), cedar, brook), LATER.multipliedBy(2)));
    }

    @Test void withoutAnyRowThereIsNothingToChoose() {
        assertEquals(Optional.empty(), next(ready(), Duration.ZERO));
        assertTrue(look.open(ready()));
        assertEquals(Optional.of("Cedar Foods"), next(ready(cedar), LATER));
    }
}
