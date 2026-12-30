package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.IdeaFollower;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;

import java.util.Arrays;
import java.util.List;

/**
 * Follows a rule's earlier signals to their stop, their target or the end of the holding time, with the same steps
 * the idea book uses. A signal is bought at the next day's opening price, never at the close that produced it, and
 * nothing new is bought while a case still runs.
 *
 * <p>The yardstick buys the same share every tenth day, with a stop and a target as far away in multiples of the
 * average daily range as the rule's own ones were on average.
 */
final class RuleReplay {
    /** The least chance per risk an idea needs; signals below it never became ideas and are not counted. */
    static final double RATIO = 2;
    private static final int EVERY = 10;

    private RuleReplay() {
    }

    static Cases of(Course course, List<Signal> signals) {
        int[] days = new int[signals.size()];
        float[] results = new float[signals.size()];
        double risks = 0, chances = 0;
        int count = 0, hits = 0, sessions = 0, busyUntil = -1;
        for (Signal signal : signals) {
            int entry = signal.index() + 1;
            double close = course.close[signal.index()], range = course.atr[signal.index()];
            if (signal.index() <= busyUntil || entry >= course.size() || !(range > 0) || signal.ratio(close) < RATIO) continue;
            double price = course.open[entry];
            // A gap beyond stop or target leaves nothing to buy.
            if (signal.ratio(price) <= 0) continue;
            IdeaFollower.Step step = IdeaFollower.walk(signal.stop(), signal.target(), true, course.bars(), entry, signal.horizon().sessions());
            if (step.state() == IdeaOutcome.State.OPEN) break;
            days[count] = (int) course.day(signal.index()).toEpochDay();
            results[count++] = (float) ((step.price() / price - 1) * 100 - IdeaFollower.COSTS_PERCENT);
            if (step.state() == IdeaOutcome.State.TARGET) hits++;
            busyUntil = step.index();
            risks += (close - signal.stop()) / range;
            chances += (signal.target() - close) / range;
            sessions += signal.horizon().sessions();
        }
        if (count == 0) return Cases.NONE;
        return new Cases(Arrays.copyOf(days, count), Arrays.copyOf(results, count), hits, usual(course, risks / count, chances / count, sessions / count));
    }

    /** Mean result of buying on any day with stop and target so many average daily ranges away. */
    static double usual(Course course, double risk, double chance, int sessions) {
        List<DailyBar> bars = course.bars();
        double sum = 0;
        int cases = 0;
        for (int i = 50; i + 1 < bars.size(); i++) {
            // Counted by the calendar, so that the same days are taken however long the history is.
            if (Math.floorMod(bars.get(i).session().toEpochDay(), EVERY * 7 / 5) != 0 || !(course.atr[i] > 0)) continue;
            double stop = course.close[i] - risk * course.atr[i], target = course.close[i] + chance * course.atr[i];
            double price = course.open[i + 1];
            if (stop <= 0 || price <= stop || price >= target) continue;
            IdeaFollower.Step step = IdeaFollower.walk(stop, target, true, bars, i + 1, sessions);
            if (step.state() == IdeaOutcome.State.OPEN) continue;
            sum += (step.price() / price - 1) * 100 - IdeaFollower.COSTS_PERCENT;
            cases++;
        }
        return cases < 10 ? Double.NaN : sum / cases;
    }
}
