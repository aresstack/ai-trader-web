package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * The first close above the highest price of three months, where that price is at least two weeks
 * old and the share came close to it more than once. The old high is the line the case shows.
 */
final class Breakouts implements CaseFinder {
    private static final int WINDOW = 60;

    @Override public ReplayExercise exercise() {
        return ReplayExercise.BREAKOUT;
    }

    @Override public List<ReplayCase> find(ReplayCourse course, RandomGenerator random) {
        CourseFigures figures = CourseFigures.of(course.bars());
        List<ReplayCase> cases = new ArrayList<>();
        for (int i = ReplayCase.SHORTEST_HISTORY; i < course.size(); i++) {
            double level = level(figures, i);
            if (Double.isNaN(level) || !CaseFinder.sound(exercise(), course, figures, i)) continue;
            cases.add(ReplayCase.trade(exercise(), course, i, level));
        }
        return cases;
    }

    /** The old high this day closed above; NaN when it did nothing of the kind. */
    static double level(CourseFigures figures, int i) {
        double level = figures.highest(i - 1, WINDOW);
        if (figures.close(i) <= level) return Double.NaN;
        double usual = figures.usualRange(i - 1);
        int touches = 0, last = -WINDOW;
        for (int k = i - WINDOW; k < i; k++) {
            if (figures.high(k) >= level && k > i - 10) return Double.NaN;
            if (figures.high(k) >= level - 0.7 * usual) {
                if (k - last >= 5) touches++;
                last = k;
            }
        }
        return touches >= 2 ? level : Double.NaN;
    }
}
