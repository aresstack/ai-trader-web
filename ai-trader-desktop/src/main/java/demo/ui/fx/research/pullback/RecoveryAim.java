package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.finder.UsualExpectation;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackDay;
import com.aresstack.aitrader.domain.pullback.SimilarCases;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

/**
 * What a warrant bought after a fall has to fit: the price comes back to where it was, in the time similar falls
 * needed for that, and the stop is the one of the plan.
 *
 * @param whole    whether the target is the price before the fall; after a deep fall it is only what the price usually
 *                 moves in that time
 * @param measured whether the time comes from similar falls, not from how long the user usually holds
 */
record RecoveryAim(Expectation expectation, boolean whole, boolean measured) {
    private static final int LONGEST = 365;
    /** Daily changes the usual fluctuation is measured by. */
    private static final int MEASURED = 120;
    private static final int YEAR = 252;

    /** Empty where no entry makes sense. */
    static Optional<RecoveryAim> of(PullbackCase found, TraderProfile trader) {
        Pullback pullback = found.pullback();
        double price = pullback.drop().price(), before = pullback.drop().before();
        if (found.plan() == null || pullback.noLoss() || price <= 0 || before <= price) return Optional.empty();
        int held = UsualExpectation.days(trader.horizon()), days = days(pullback.cases(), held);
        double usual = ProductRules.usualMove(volatility(found.days()), days);
        boolean whole = before / price - 1 <= usual;
        // Prices the window names elsewhere are the same here; only an estimate is a round figure.
        BigDecimal target = whole ? exact(before) : UsualExpectation.round(price * (1 + usual));
        BigDecimal stop = exact(found.plan().stop());
        if (target.doubleValue() <= price) return Optional.empty();
        return Optional.of(new RecoveryAim(new Expectation(Expectation.View.RISES, target, days, trader.stakePerTrade(), trader.lossPerTrade(),
                stop.doubleValue() < price ? stop : null), whole, days != held));
    }

    private static BigDecimal exact(double price) {
        return BigDecimal.valueOf(price).setScale(price >= 1 ? 2 : 4, RoundingMode.HALF_UP);
    }

    /** Calendar days until half of the similar falls were made up, but never shorter than the user usually holds. */
    static int days(SimilarCases cases, int usual) {
        SimilarCases.Recovery recovery = cases == null ? null : cases.recovery();
        int needed = recovery == null || !recovery.enough() || recovery.sessions() <= 0 ? 0 : (int) Math.round(recovery.sessions() * 7 / 5.0);
        return Math.min(LONGEST, Math.max(usual, needed));
    }

    /** Annual fluctuation of the last months as a fraction. */
    static double volatility(List<PullbackDay> days) {
        int from = Math.max(1, days.size() - MEASURED), count = 0;
        double sum = 0, squares = 0;
        for (int i = from; i < days.size(); i++) {
            if (days.get(i - 1).close() <= 0 || days.get(i).close() <= 0) continue;
            double change = Math.log(days.get(i).close() / days.get(i - 1).close());
            sum += change;
            squares += change * change;
            count++;
        }
        if (count < 20) return UsualExpectation.ASSUMED_VOLATILITY;
        double mean = sum / count;
        return Math.sqrt(Math.max(0, squares / count - mean * mean) * YEAR);
    }
}
