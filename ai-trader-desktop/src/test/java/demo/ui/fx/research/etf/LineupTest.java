package demo.ui.fx.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import org.junit.jupiter.api.Test;

import java.util.List;

import static demo.ui.fx.research.etf.EtfFixtures.listed;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which funds stand side by side, and in which colours. */
class LineupTest {
    private static final EtfFund WORLD = listed("DEMO1", "Demo World", "World", Distribution.ACCUMULATING), ALL = listed("DEMO2", "Demo All-World", "All-World", Distribution.ACCUMULATING),
            PAYING = listed("DEMO3", "Demo Dividend", "Dividend", Distribution.DISTRIBUTING), OTHER = listed("DEMO4", "Muster World", "World", Distribution.ACCUMULATING),
            THIRD = listed("DEMO5", "Amundi World", "World", Distribution.ACCUMULATING);

    @Test void asLongAsNothingIsTickedItSuggestsOtherIndexesThenOtherCompanies() {
        assertEquals(List.of("DEMO1", "DEMO2", "DEMO4"), Lineup.suggestion(List.of(WORLD, PAYING, OTHER, ALL, THIRD)), "no fund that pays out beside one that does not");
        assertEquals(List.of("DEMO1", "DEMO4", "DEMO5"), Lineup.suggestion(List.of(WORLD, OTHER, THIRD)));
        assertEquals(List.of("DEMO3"), Lineup.suggestion(List.of(PAYING, WORLD)));
        assertEquals(List.of(), Lineup.suggestion(List.of()));
    }

    @Test void theSelectedFundStandsBesideTheTickedOnes() {
        Lineup lineup = new Lineup();
        lineup.show(List.of(WORLD, OTHER, ALL), "DEMO1");
        assertEquals(List.of("DEMO1", "DEMO2", "DEMO4"), lineup.funds());
        lineup.select("DEMO3");
        assertEquals(List.of("DEMO3", "DEMO1", "DEMO2", "DEMO4"), lineup.funds());
        assertTrue(lineup.tick("DEMO5", true));
        assertEquals(List.of("DEMO3", "DEMO5"), lineup.funds(), "what the user ticks takes the place of what was suggested");
        lineup.select("DEMO5");
        assertEquals(List.of("DEMO5"), lineup.funds());
    }

    @Test void anotherListBeginsWithTheFirstColourAgain() {
        Lineup lineup = new Lineup();
        lineup.show(List.of(WORLD, OTHER, ALL), "DEMO1");
        assertEquals(0, lineup.colour("DEMO1"));
        lineup.show(List.of(PAYING), "DEMO3");
        assertEquals(List.of("DEMO3"), lineup.funds());
        assertEquals(0, lineup.colour("DEMO3"), "nothing of the list before is left to hold it");
    }

    @Test void aFundKeepsItsColourWhateverHappensToTheOthers() {
        Lineup lineup = new Lineup();
        for (String isin : List.of("A", "B", "C")) assertTrue(lineup.tick(isin, true));
        assertTrue(lineup.full());
        assertFalse(lineup.tick("D", true));
        assertEquals(List.of(0, 1, 2, -1), List.of(lineup.colour("A"), lineup.colour("B"), lineup.colour("C"), lineup.colour("D")));
        lineup.tick("A", false);
        assertEquals(List.of(-1, 1, 2), List.of(lineup.colour("A"), lineup.colour("B"), lineup.colour("C")));
        lineup.select("D");
        assertEquals(0, lineup.colour("D"), "the first free one");
        lineup.tick(List.of("C", "E", "F", "G"));
        assertEquals(List.of("C", "E", "F"), lineup.ticked());
        assertEquals(2, lineup.colour("C"));
    }
}
