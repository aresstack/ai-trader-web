package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Sharp falls: at least twelve percent below the highest price of the last 25 days, far more than
 * the share usually moves, and the low no older than five days. Of each fall one day is drawn, so
 * some cases ask in the middle of it and some after the first quiet days.
 */
final class FallingKnives implements CaseFinder {
    private static final int WINDOW = 25;
    private static final double FALL = 0.12, RANGES = 3.5;

    @Override public ReplayExercise exercise() {
        return ReplayExercise.FALLING_KNIFE;
    }

    @Override public List<ReplayCase> find(ReplayCourse course, RandomGenerator random) {
        CourseFigures figures = CourseFigures.of(course.bars());
        List<ReplayCase> cases = new ArrayList<>();
        List<Integer> fall = new ArrayList<>();
        for (int i = ReplayCase.SHORTEST_HISTORY; i < course.size(); i++) {
            boolean falling = falling(figures, i);
            if (falling) fall.add(i);
            // A week without a fall separates one from the next.
            if (!fall.isEmpty() && (i - fall.get(fall.size() - 1) > 5 || i == course.size() - 1)) {
                int day = fall.get(random.nextInt(fall.size()));
                if (CaseFinder.sound(exercise(), course, figures, day)) cases.add(ReplayCase.trade(exercise(), course, day));
                fall.clear();
            }
        }
        return cases;
    }

    static boolean falling(CourseFigures figures, int i) {
        double fallen = 1 - figures.close(i) / figures.highest(i, WINDOW);
        if (fallen < FALL || i - figures.lowestDay(i, WINDOW) > 5) return false;
        return fallen >= RANGES * figures.usualRange(i - WINDOW) / figures.close(i - WINDOW);
    }
}
