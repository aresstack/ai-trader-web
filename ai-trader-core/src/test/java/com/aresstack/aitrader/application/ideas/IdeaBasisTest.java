package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.idea;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** When the ideas of the first hours have to prove themselves again. */
class IdeaBasisTest {
    private static final TradeIdea FIRST = idea("1", share("A", ""), EVENING, TODAY, Horizon.WEEKS), SECOND = idea("2", share("B", ""), EVENING, TODAY, Horizon.WEEKS);
    private static final IdeaBasis BEGIN = IdeaBasis.NONE.next(Map.of("kurs", 127L), List.of(FIRST));

    @Test void theFirstMeasurementIsOnlyNoted() {
        assertEquals(new IdeaBasis(Map.of("kurs", 127L), Set.of()), BEGIN);
        assertEquals(BEGIN, BEGIN.next(Map.of("kurs", 240L), List.of(FIRST)), "less than twice as many change little");
        assertEquals(BEGIN, BEGIN.next(Map.of("kurs", 0L), List.of(FIRST)), "a source that measures nothing just now says nothing");
    }

    @Test void twiceAsManyCasesPutEveryRunningIdeaToTheTest() {
        IdeaBasis more = BEGIN.next(Map.of("kurs", 1859L), List.of(FIRST, SECOND.by("handel")));

        assertEquals(new IdeaBasis(Map.of("kurs", 1859L), Set.of("1")), more, "an advisor's idea rests on the advisor's word");
        assertEquals(more, more.next(Map.of("kurs", 1870L), List.of(FIRST, SECOND)), "what came up since then does not");
        assertEquals(Set.of(), more.without(Set.of("1")).early(), "confirmed");
        assertEquals(Set.of(), more.next(Map.of("kurs", 1870L), List.of(SECOND)).early(), "over");
    }

    @Test void aHandfulOfNewCasesOfARareRuleIsNoReason() {
        IdeaBasis rare = IdeaBasis.NONE.next(Map.of("selten", 12L), List.of());

        assertEquals(Set.of(), rare.next(Map.of("selten", 40L), List.of(FIRST)).early());
        assertEquals(Set.of("1"), rare.next(Map.of("selten", 112L), List.of(FIRST)).early());
    }
}
