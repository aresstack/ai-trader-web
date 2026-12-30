package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackDay;
import com.aresstack.aitrader.domain.pullback.PullbackPlan;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a warrant bought after a fall has to fit. */
class RecoveryAimTest {
    /** Usually holds for some weeks. */
    private static final TraderProfile TRADER = TraderProfile.standard();
    private static final PullbackPlan PLAN = new PullbackPlan(90, 92, 87.37, 96.5, "");

    /** 130 days that go up and down by this part of the price every day. */
    private static List<PullbackDay> days(double swing) {
        List<PullbackDay> days = new ArrayList<>();
        for (int i = 0; i < 130; i++) {
            double close = i % 2 == 0 ? 100 : 100 * (1 + swing);
            days.add(new PullbackDay(Falls.MONDAY.minusDays(130 - i), close, close, close, close, 1_000, Double.NaN));
        }
        return days;
    }

    private static Optional<RecoveryAim> aim(Pullback row, double swing, PullbackPlan plan) {
        return RecoveryAim.of(new PullbackCase(row, days(swing), null, plan, List.of(), List.of(), Map.of(), Falls.EVENING), TRADER);
    }

    @Test void thePriceBeforeTheFallIsTheTargetWhenItCanGetThereInThatTime() {
        RecoveryAim aim = aim(Falls.fall("Halden Micro", -6), 0.03, PLAN).orElseThrow();
        assertTrue(aim.whole());
        assertEquals(new BigDecimal("100.00"), aim.expectation().target());
        assertEquals(new BigDecimal("87.37"), aim.expectation().stop(), "the stop of the plan to the cent, not a round figure");
        assertFalse(aim.measured(), "without earlier cases the time is what the user usually holds");
    }

    @Test void afterADeepFallOnlyWhatThePriceUsuallyMoves() {
        RecoveryAim aim = aim(Falls.fall("Halden Micro", -40), 0.01, new PullbackPlan(58, 60, 55, 63, "")).orElseThrow();
        assertFalse(aim.whole());
        double usual = ProductRules.usualMove(RecoveryAim.volatility(days(0.01)), aim.expectation().days());
        assertEquals(60 * (1 + usual), aim.expectation().target().doubleValue(), 0.3);
        assertTrue(aim.expectation().target().doubleValue() < 100);
    }

    @Test void theTimeIsWhatSimilarFallsNeededButNeverShorterThanTheUserHolds() {
        assertEquals(28, RecoveryAim.days(null, 28));
        assertEquals(28, RecoveryAim.days(Falls.cases(120, new SimilarCases.Recovery(120, 0.7, 10)), 28));
        assertEquals(84, RecoveryAim.days(Falls.cases(120, new SimilarCases.Recovery(120, 0.7, 60)), 28), "60 trading days are twelve weeks");
        assertEquals(28, RecoveryAim.days(Falls.cases(8, new SimilarCases.Recovery(8, 0.7, 60)), 28), "eight cases say nothing");
        assertEquals(365, RecoveryAim.days(Falls.cases(120, new SimilarCases.Recovery(120, 0.5, 248 + 60)), 28));
        assertTrue(aim(Falls.fall("Halden Micro", -6, CauseFinding.OPEN, null, Falls.cases(120, new SimilarCases.Recovery(120, 0.7, 60))), 0.03, PLAN).orElseThrow().measured());
    }

    @Test void whereNothingCanBeBoughtThereIsNoAim() {
        assertEquals(Optional.empty(), aim(Falls.fall("Halden Micro", -6), 0.03, null), "no plan");
        PriceAdjustment dividend = new PriceAdjustment(PriceAdjustment.Kind.DIVIDEND, Falls.MONDAY, -1.0, "", true);
        assertEquals(Optional.empty(), aim(Falls.fall("Cedar Foods", -1.1, CauseFinding.OPEN, dividend, null), 0.03, PLAN), "nothing was lost, so nothing comes back");
    }
}
