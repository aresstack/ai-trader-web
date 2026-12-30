package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/** A share bought one to four weeks ago that is 5 to 25 percent ahead, more than it usually moves in a day and a half. */
final class OpenProfits implements CaseFinder {
    private static final int APART = 30;

    @Override public ReplayExercise exercise() {
        return ReplayExercise.SELLING;
    }

    @Override public List<ReplayCase> find(ReplayCourse course, RandomGenerator random) {
        CourseFigures figures = CourseFigures.of(course.bars());
        List<ReplayCase> cases = new ArrayList<>();
        for (int i = ReplayCase.SHORTEST_HISTORY + random.nextInt(APART); i < course.size(); i += APART / 2 + random.nextInt(APART)) {
            if (!CaseFinder.sound(exercise(), course, figures, i)) continue;
            List<Integer> days = new ArrayList<>();
            for (int k = i - 20; k <= i - 5; k++) if (ahead(figures, k, i)) days.add(k);
            if (!days.isEmpty()) cases.add(ReplayCase.holding(course, days.get(random.nextInt(days.size())), i));
        }
        return cases;
    }

    private static boolean ahead(CourseFigures figures, int bought, int i) {
        double gain = figures.close(i) / figures.close(bought) - 1;
        if (gain < 0.05 || gain > 0.25 || figures.close(i) - figures.close(bought) < 1.5 * figures.usualRange(i)) return false;
        // A stop two usual ranges below the purchase was not reached meanwhile.
        double stop = figures.close(bought) - 2 * figures.usualRange(bought);
        for (int k = bought + 1; k <= i; k++) if (figures.low(k) <= stop) return false;
        return true;
    }
}
