package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static demo.ui.fx.research.pullback.Falls.fall;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which falls stand in the list, in which order, and which one is looked at first. */
class PullbackRowsTest {
    private final Pullback halden = fall("Halden Micro", -8), cedar = fall("Cedar Foods", -4.96), brook = fall("Brook Utilities", -0.6);

    private static List<String> names(List<Pullback> rows) {
        return rows.stream().map(row -> row.stock().name()).toList();
    }

    private static Optional<String> name(Optional<Pullback> row) {
        return row.map(found -> found.stock().name());
    }

    private static PullbackList list(List<Pullback> rows) {
        return new PullbackList(PullbackUniverse.USA, PullbackSpan.TODAY, rows, rows.size(), new PullbackList.Progress(PullbackList.State.READY, 60, 60, 0, 0, ""), "", null, Falls.MONDAY, Falls.EVENING);
    }

    @Test void whatIsShownAsFivePercentBelongsToTheFallsOfFivePercent() {
        assertEquals(List.of("Halden Micro", "Cedar Foods"), names(PullbackRows.wanted(List.of(halden, cedar, brook), 5, false)));
        assertEquals(List.of("Halden Micro", "Cedar Foods", "Brook Utilities"), names(PullbackRows.wanted(List.of(halden, cedar, brook), 0, false)));
    }

    @Test void whatWasDismissedIsOnlyThereWhenItIsAskedFor() {
        Pullback gone = Falls.marked(halden, PullbackMark.Kind.DISMISSED), watched = Falls.marked(cedar, PullbackMark.Kind.WATCHED);
        assertEquals(List.of("Cedar Foods"), names(PullbackRows.wanted(List.of(gone, watched), 0, false)));
        assertEquals(List.of("Halden Micro", "Cedar Foods"), names(PullbackRows.wanted(List.of(gone, watched), 0, true)));
    }

    @Test void whileTheUserPointsAtTheListNoRowMovesAway() {
        Pullback deeper = fall("Cedar Foods", -9.5), other = fall("Delta Air Demo", -12);
        List<Pullback> held = PullbackRows.held(List.of(halden, cedar, brook), List.of(other, deeper, halden));
        assertEquals(List.of("Halden Micro", "Cedar Foods", "Delta Air Demo"), names(held), "the order stays, what is gone goes, what is new comes last");
        assertEquals(-9.5, held.get(1).drop().percent(), "with the present figures");
    }

    @Test void onlyRowsOfTheSameChoiceStayWhereTheyAre() {
        Duration longAgo = Duration.ofMinutes(1);
        assertTrue(PullbackRows.stay(longAgo, true, false), "the mouse is at work among them");
        assertTrue(PullbackRows.stay(Duration.ZERO, false, true), "the menu of one of them is open");
        assertFalse(PullbackRows.stay(longAgo, false, false), "nobody points at them");
        assertFalse(PullbackRows.stay(Duration.ofMillis(500), true, false), "the list is still filling");
        assertFalse(PullbackRows.stay(null, true, true), "the falls of a week do not stand in the order of today");
    }

    @Test void whenNothingHasFallenThatIsSaidInAWholeSentence() {
        assertEquals("Keine dieser 7 Aktien ist heute gefallen.", PullbackRows.none(7, PullbackSpan.TODAY, true));
        assertEquals("Keine dieser 7 Aktien ist am letzten Handelstag gefallen.", PullbackRows.none(7, PullbackSpan.TODAY, false), "on a Sunday");
        assertEquals("Keine dieser 7 Aktien ist in 3 Tagen gefallen.", PullbackRows.none(7, PullbackSpan.THREE_DAYS, false));
        assertEquals("Die Aktie ist in einer Woche nicht gefallen.", PullbackRows.none(1, PullbackSpan.WEEK, true));
    }

    @Test void theStockOfTheOtherWindowsComesFirstWhenItHasReallyFallen() {
        List<Pullback> rows = List.of(halden, cedar, brook);
        assertEquals(Optional.of("Cedar Foods"), name(PullbackRows.first(list(rows), rows, cedar.isin().toLowerCase())));
        assertEquals(Optional.of("Halden Micro"), name(PullbackRows.first(list(rows), rows, brook.isin())), "a slight fall needs no explanation");
        assertEquals(Optional.of("Halden Micro"), name(PullbackRows.first(list(rows), rows, "")));
        assertEquals(Optional.empty(), PullbackRows.first(list(List.of()), List.of(), cedar.isin()));
    }

    @Test void otherwiseTheOneMostWorthALookNotTheLargest() {
        Pullback fallen = Falls.judged(fall("Halden Micro", -14, Falls.because(CauseKind.GUIDANCE, "", Falls.report("Halden Micro senkt den Ausblick", "2026-03-16T07:30:00Z"))), PullbackVerdict.Stance.AVOID);
        Pullback chance = Falls.judged(fall("Cedar Foods", -6, Falls.because(CauseKind.DOWNGRADE, "", Falls.report("Cedar Foods herabgestuft", "2026-03-16T07:30:00Z"))), PullbackVerdict.Stance.LOOK);
        List<Pullback> rows = List.of(fallen, chance);
        assertEquals(Optional.of("Cedar Foods"), name(PullbackRows.first(list(rows), rows, "")));
        // When there is nothing but everyday noise, the largest move is still something to look at.
        assertEquals(Optional.of("Brook Utilities"), name(PullbackRows.first(list(List.of(brook)), List.of(brook), null)));
    }

    /** Nothing speaks against a stock that has hardly moved, but it does not come before one that has really fallen. */
    @Test void aSmallFallComesBehindEveryRealOne() {
        Pullback cut = Falls.judged(fall("Halden Micro", -4.1, Falls.because(CauseKind.GUIDANCE, "", Falls.report("Halden Micro senkt den Ausblick", "2026-03-16T07:30:00Z"))), PullbackVerdict.Stance.AVOID);
        Pullback small = Falls.judged(fall("Brook Utilities", -1.4, Falls.because(CauseKind.MARKET, "")), PullbackVerdict.Stance.LOOK);
        List<Pullback> rows = List.of(cut, small);
        assertEquals(List.of("Halden Micro", "Brook Utilities"), names(list(rows).interesting(5)));
        assertEquals(Optional.of("Halden Micro"), name(PullbackRows.first(list(rows), rows, "")));
    }

    @Test void afterDismissingTheNextOneBelowIsLookedAt() {
        List<Pullback> rows = List.of(halden, cedar, brook);
        assertEquals(Optional.of("Cedar Foods"), name(PullbackRows.beside(rows, halden.isin())));
        assertEquals(Optional.of("Cedar Foods"), name(PullbackRows.beside(rows, brook.isin())), "at the end the one above");
        assertEquals(Optional.empty(), PullbackRows.beside(List.of(halden), halden.isin()));
        assertEquals(Optional.empty(), PullbackRows.beside(rows, "elsewhere"));
    }
}
