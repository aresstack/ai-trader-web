package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.trading.Finding;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which buy signals of a review are worth following: only of strategies that did better than holding, often enough. */
class StrategyReviewTest {
    private static final Instant START = Instant.parse("2021-03-01T15:00:00Z");

    @Test void onlyAStrategyThatBeatHoldingOftenEnoughIsConvincing() {
        StrategyTrial good = trial("good", StrategyTrial.State.BUY, 12, 55), best = trial("best", StrategyTrial.State.BUY, 10, 80),
                worse = trial("worse", StrategyTrial.State.BUY, 30, 20), rare = trial("rare", StrategyTrial.State.BUY, 9, 90),
                waiting = trial("waiting", StrategyTrial.State.WAIT, 40, 95);
        StrategyReview review = review(50, good, worse, rare, best, waiting);

        assertEquals(List.of("best", "good"), review.convincing().stream().map(trial -> trial.strategy().id()).toList(), "the best first, no signal is no signal");
        assertEquals(4, review.buying().size(), "the others said to buy as well");
        assertFalse(review.proven(worse), "holding brought more");
        assertFalse(review.proven(rare), "nine purchases prove nothing");
        assertTrue(review.proven(waiting), "it has proven itself, whether it says something now or not");
        assertTrue(review.better(rare) && !review.better(worse), "better it was, only not often enough");
    }

    @Test void aLeadFromOneHalfOfTheTimeIsNoProof() {
        StrategyTrial early = trial("early", StrategyTrial.State.BUY, 20, 90, new StrategyTrial.Halves(60, -5)),
                late = trial("late", StrategyTrial.State.BUY, 20, 90, new StrategyTrial.Halves(-5, 60));
        StrategyReview review = review(50, early, late);
        assertTrue(review.convincing().isEmpty());
        assertTrue(review.better(early) && review.better(late));
        assertEquals(LocalDate.of(2023, 8, 30), review.middle());
    }

    @Test void withoutAPastNothingIsProven() {
        StrategyTrial fine = trial("fine", StrategyTrial.State.BUY, 20, 70);
        StrategyReview none = StrategyReview.none(List.of(fine), Finding.blocking("DATA_MISSING", "Zu wenige Kurse."));
        assertFalse(none.proven(fine));
        assertTrue(none.convincing().isEmpty());
        StrategyTrial unchecked = StrategyTrial.notChecked(fine.strategy(), null, "Braucht einen Plan.");
        assertFalse(review(-5, unchecked).proven(unchecked), "what was not checked is not better than a loss");
    }

    private static StrategyReview review(double hold, StrategyTrial... trials) {
        return new StrategyReview(LocalDate.of(2021, 3, 1), LocalDate.of(2026, 2, 27), hold, 20, ReviewCosts.NONE, List.of(trials), Map.of(), List.of());
    }

    /** A strategy with so many finished purchases and one still open. */
    private static StrategyTrial trial(String id, StrategyTrial.State state, int finished, double result) {
        return trial(id, state, finished, result, new StrategyTrial.Halves(5, 5));
    }

    private static StrategyTrial trial(String id, StrategyTrial.State state, int finished, double result, StrategyTrial.Halves halves) {
        List<ReviewTrade> trades = IntStream.rangeClosed(0, finished).mapToObj(at -> {
            Instant day = START.plus(Duration.ofDays(20L * at));
            boolean open = at == finished;
            return new ReviewTrade(day, day.plus(Duration.ofDays(1)), BigDecimal.TEN, open ? null : day.plus(Duration.ofDays(9)), BigDecimal.valueOf(11), 1, "", "");
        }).toList();
        StrategyDefinition strategy = new StrategyDefinition(id, "Strategie " + id, StrategyDefinition.Kind.ENTRY, 1, "", "", "", List.of(), List.of(), List.of());
        StrategySpec spec = new StrategySpec(id, 1, Map.of(), AggregationPeriod.ONE_DAY, null);
        return new StrategyTrial(strategy, spec, state, START, BigDecimal.TEN, "", "", "nach zehn Tagen", trades, result, 10, 50, halves);
    }
}
