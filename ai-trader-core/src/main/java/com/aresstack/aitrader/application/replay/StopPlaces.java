package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Days on which people buy: a share in a rising trend turns up again after a pullback, one closes
 * above its old high, or one recovers after a sharp fall. At most one case in six weeks.
 */
final class StopPlaces implements CaseFinder {
    private static final int APART = 30;

    @Override public ReplayExercise exercise() {
        return ReplayExercise.STOP;
    }

    @Override public List<ReplayCase> find(ReplayCourse course, RandomGenerator random) {
        CourseFigures figures = CourseFigures.of(course.bars());
        List<ReplayCase> cases = new ArrayList<>();
        int next = ReplayCase.SHORTEST_HISTORY + random.nextInt(APART);
        for (int i = next; i < course.size(); i++) {
            if (i < next || !(pullback(figures, i) || recovery(figures, i) || !Double.isNaN(Breakouts.level(figures, i)))) continue;
            if (!CaseFinder.sound(exercise(), course, figures, i)) continue;
            cases.add(ReplayCase.trade(exercise(), course, i));
            next = i + APART;
        }
        return cases;
    }

    /** Close to a rising mean of 50 days after giving back a part, and up again today. */
    private static boolean pullback(CourseFigures figures, int i) {
        double line = figures.average(i, 50), usual = figures.usualRange(i);
        double fallen = 1 - figures.close(i) / figures.highest(i, 20);
        return line > figures.average(i - 20, 50) && Math.abs(figures.close(i) - line) <= 1.2 * usual && fallen >= 0.03 && fallen <= 0.15
                && figures.close(i) > figures.close(i - 1) && i - figures.lowestDay(i, 10) <= 4;
    }

    /** After a sharp fall the first close above the high of the day before. */
    private static boolean recovery(CourseFigures figures, int i) {
        int since = i - figures.lowestDay(i, 10);
        return since >= 1 && since <= 5 && FallingKnives.falling(figures, i) && figures.close(i) > figures.high(i - 1);
    }
}
