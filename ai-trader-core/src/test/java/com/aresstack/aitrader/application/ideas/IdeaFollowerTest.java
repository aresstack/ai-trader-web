package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.bar;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An idea is followed by daily prices to its stop, its target or its end, in doubt to its disadvantage. */
class IdeaFollowerTest {
    private static final IdeaSecurity SHARE = IdeaFixtures.share("A", "Maschinenbau");
    /** Weeks later, so that every bar of a test is a finished day. */
    private static final Instant LATER = Instant.parse("2026-09-01T18:00:00Z");

    private static IdeaOutcome follow(TradeIdea idea, List<DailyBar> after) {
        List<DailyBar> bars = new ArrayList<>(IdeaFixtures.flat(TODAY, 80, 100));
        bars.addAll(after);
        return IdeaFollower.follow(idea, IdeaStock.of(SHARE, bars, true, LATER), List.of(), 0.5, null);
    }

    private static TradeIdea idea() {
        return IdeaFixtures.idea("i", SHARE, EVENING, TODAY, Horizon.DAYS);
    }

    private static LocalDate day(int n) {
        return MarketDays.plus("de", TODAY, n);
    }

    @Test void reachesTheTarget() {
        IdeaOutcome outcome = follow(idea(), List.of(bar(day(1), 100, 104, 99, 103), bar(day(2), 103, 113, 102, 111)));

        assertEquals(IdeaOutcome.State.TARGET, outcome.state());
        assertEquals(day(2), outcome.day());
        assertEquals(0, outcome.price().compareTo(d(112)));
        assertEquals(12, outcome.percent(), 1e-9);
        assertEquals(11.5, outcome.afterCosts(), 1e-9);
        assertEquals(2, outcome.sessions());
    }

    @Test void aDayThatTouchedBothCountsAsStopped() {
        IdeaOutcome outcome = follow(idea(), List.of(bar(day(1), 100, 115, 94, 110)));

        assertEquals(IdeaOutcome.State.STOP, outcome.state());
        assertEquals(-5, outcome.percent(), 1e-9);
    }

    @Test void aGapBelowTheStopCostsMoreThanTheStop() {
        IdeaOutcome outcome = follow(idea(), List.of(bar(day(1), 90, 92, 88, 91)));

        assertEquals(IdeaOutcome.State.STOP, outcome.state());
        assertEquals(-10, outcome.percent(), 1e-9);
    }

    @Test void endsAtTheCloseWhenItsTimeIsUp() {
        List<DailyBar> quiet = new ArrayList<>();
        for (int n = 1; n <= 15; n++) quiet.add(bar(day(n), 101, 102, 100, 101));

        IdeaOutcome outcome = follow(idea(), quiet);

        assertEquals(IdeaOutcome.State.EXPIRED, outcome.state());
        assertEquals(Horizon.DAYS.sessions(), outcome.sessions());
        assertEquals(day(10), outcome.day());
        assertEquals(1, outcome.percent(), 1e-9);
    }

    @Test void whatHappenedBeforeItWasWrittenDownDoesNotCount() {
        // Written down in the middle of the day: that day's low may lie before it and is not held against it.
        TradeIdea noon = IdeaFixtures.idea("i", SHARE, Instant.parse("2026-03-11T11:00:00Z"), TODAY, Horizon.DAYS);

        IdeaOutcome same = follow(noon, List.of(bar(day(1), 100, 101, 90, 100)));
        assertEquals(IdeaOutcome.State.OPEN, same.state());

        // In the evening before, the whole day counts.
        assertEquals(IdeaOutcome.State.STOP, follow(idea(), List.of(bar(day(1), 100, 101, 90, 100))).state());
    }

    @Test void theRunningDayDecidesNothing() {
        List<DailyBar> bars = new ArrayList<>(IdeaFixtures.flat(TODAY, 80, 100));
        bars.add(bar(day(1), 100, 113, 99, 109));
        IdeaStock during = IdeaStock.of(SHARE, bars, true, Instant.parse("2026-03-11T14:00:00Z"));

        IdeaOutcome outcome = IdeaFollower.follow(idea(), during, List.of(), 0.5, null);

        assertEquals(IdeaOutcome.State.OPEN, outcome.state());
        assertEquals(9, outcome.percent(), 1e-9, "the newest price is shown all the same");
    }

    @Test void aSplitMovesStopAndTargetAlong() {
        // Two for one: the whole course is halved afterwards, also the day the idea was written down.
        List<DailyBar> halved = new ArrayList<>(IdeaFixtures.flat(TODAY, 80, 50));
        halved.add(bar(day(1), 50, 51, 49, 50.5));

        IdeaOutcome outcome = IdeaFollower.follow(idea(), IdeaStock.of(SHARE, halved, true, LATER), List.of(), 0.5, null);

        assertEquals(IdeaOutcome.State.OPEN, outcome.state(), "half the price is no loss");
        assertEquals(1, outcome.percent(), 1e-9);
    }

    @Test void aFallingIdeaGainsWhenThePriceFalls() {
        TradeIdea falling = new TradeIdea("f", SHARE, Horizon.DAYS, EVENING, TODAY, d(100), PriceLevels.of(100, 104, 90), "",
                idea().reasons(), List.of(), "", List.of(), null, List.of("x"), TradeIdea.RULES, List.of(), List.of());

        IdeaOutcome won = follow(falling, List.of(bar(day(1), 99, 100, 89, 91)));
        IdeaOutcome lost = follow(falling, List.of(bar(day(1), 101, 105, 100, 104)));

        assertEquals(10, won.percent(), 1e-9);
        assertEquals(IdeaOutcome.State.STOP, lost.state());
        assertEquals(-4, lost.percent(), 1e-9);
    }

    @Test void isComparedWithTheMarketOverTheSameDays() {
        List<DailyBar> index = new ArrayList<>(IdeaFixtures.flat(TODAY, 20, 1000));
        index.add(bar(day(1), 1000, 1010, 990, 1005));
        index.add(bar(day(2), 1005, 1040, 1000, 1030));
        List<DailyBar> bars = new ArrayList<>(IdeaFixtures.flat(TODAY, 80, 100));
        bars.add(bar(day(1), 100, 104, 99, 103));
        bars.add(bar(day(2), 103, 113, 102, 111));

        IdeaOutcome outcome = IdeaFollower.follow(idea(), IdeaStock.of(SHARE, bars, true, LATER), index, 0.5, null);

        assertEquals(3, outcome.market(), 1e-9);
        assertEquals(8.5, outcome.againstMarket().orElseThrow(), 1e-9);
        assertNull(IdeaFollower.market(IdeaFixtures.flat(TODAY.minusDays(40), 10, 1000), TODAY, day(2)), "an index that ends too early compares nothing");
    }

    @Test void onlyAYoungIdeaAtAStillGoodPriceCanBeFollowed() {
        TradeIdea idea = idea();

        assertTrue(IdeaFollower.followable(idea, IdeaOutcome.fresh(idea), 2));
        assertFalse(IdeaFollower.followable(idea, new IdeaOutcome(IdeaOutcome.State.OPEN, TODAY, d(105), 5, 4.5, null, 1), 2), "ran away");
        assertFalse(IdeaFollower.followable(idea, new IdeaOutcome(IdeaOutcome.State.OPEN, TODAY, d(100), 0, 0, null, 8), 2), "too old");
        assertFalse(IdeaFollower.followable(idea, new IdeaOutcome(IdeaOutcome.State.STOP, TODAY, d(95), -5, -5.5, null, 1), 2), "over");
        assertTrue(IdeaFollower.followable(idea, new IdeaOutcome(IdeaOutcome.State.OPEN, TODAY, d(98), -2, -2.5, null, 1), 2), "a little cheaper is only better");
        assertFalse(IdeaFollower.followable(idea, new IdeaOutcome(IdeaOutcome.State.OPEN, TODAY, d(96), -4, -4.5, null, 1), 2), "as good as wrong");
    }

    @Test void whyItIsTooLateIsSaidInPlainWords() {
        TradeIdea idea = idea();

        assertEquals("", IdeaFollower.missed(idea, IdeaOutcome.fresh(idea), 2));
        assertEquals("Der Einstieg liegt schon 8 Handelstage zurück", IdeaFollower.missed(idea, new IdeaOutcome(IdeaOutcome.State.OPEN, TODAY, d(100), 0, 0, null, 8), 2));
        assertEquals("Der Kurs ist dem Stopp schon zu nah", IdeaFollower.missed(idea, new IdeaOutcome(IdeaOutcome.State.OPEN, TODAY, d(96), -4, -4.5, null, 1), 2));
        assertEquals("Der Kurs ist schon ein Stück zum Ziel gelaufen, was bleibt, ist für das Risiko zu wenig",
                IdeaFollower.missed(idea, new IdeaOutcome(IdeaOutcome.State.OPEN, TODAY, d(105), 5, 4.5, null, 1), 2));
    }
}
