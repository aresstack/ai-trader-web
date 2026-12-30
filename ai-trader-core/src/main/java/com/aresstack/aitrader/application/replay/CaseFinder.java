package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;

import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Finds the days of a course an exercise can ask about. Whether a day fits is judged by that day
 * and the ones before it alone, so good and bad endings are among the finds as often as they
 * really follow.
 */
public interface CaseFinder {
    ReplayExercise exercise();

    /** @param random draws one day where several days in a row fit, so that not every case begins at the same point */
    List<ReplayCase> find(ReplayCourse course, RandomGenerator random);

    /** The finders that need nothing but prices and turnover. */
    static List<CaseFinder> basic() {
        return List.of(new FallingKnives(), new StopPlaces(), new Trends(), new Breakouts(), new OpenProfits(), new WarrantChoices());
    }

    /**
     * Whether the days shown and the days that follow can be trusted: enough of them, no weeks
     * missing, traded on nearly every day, and without a jump no share makes in a day, which is a
     * split nobody corrected or an error of the source.
     */
    static boolean sound(ReplayExercise exercise, ReplayCourse course, CourseFigures figures, int moment) {
        if (!ReplayCase.fits(exercise, course, moment)) return false;
        int from = Math.max(1, moment - ReplayCase.HISTORY), end = moment + exercise.days(), still = 0;
        for (int i = from; i <= end; i++) {
            double change = figures.close(i) / figures.close(i - 1);
            if (change < 0.56 || change > 1.8) return false;
            if (ChronoUnit.DAYS.between(course.bar(i - 1).day(), course.bar(i).day()) > 12) return false;
            if (figures.high(i) == figures.low(i)) still++;
        }
        return still <= (end - from) / 20;
    }
}
