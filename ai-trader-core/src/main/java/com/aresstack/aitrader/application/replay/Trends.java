package com.aresstack.aitrader.application.replay;

import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayChoice;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayWords;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Stretches of 60 days that clearly rise, fall or do neither. A line is laid through the closing
 * prices: a trend leads the price further than eight percent and three usual daily ranges and the
 * prices keep to the line; sideways the line leads nowhere and the price swings
 * to and fro around it. What lies in between is not asked about, because there is no right answer
 * to it.
 */
final class Trends implements CaseFinder {
    static final int SPAN = 60;
    private static final List<ReplayChoice> CHOICES = List.of(new ReplayChoice("aufwaerts", "Aufwärts"), new ReplayChoice("seitwaerts", "Seitwärts"),
            new ReplayChoice("abwaerts", "Abwärts"));
    private static final int APART = 40;
    private static final int SWINGS = 3;

    @Override public ReplayExercise exercise() {
        return ReplayExercise.TREND;
    }

    @Override public List<ReplayCase> find(ReplayCourse course, RandomGenerator random) {
        CourseFigures figures = CourseFigures.of(course.bars());
        List<ReplayCase> cases = new ArrayList<>();
        // Asked at drawn days, not at the first one that fits: a trend is not always caught at its beginning.
        for (int i = ReplayCase.SHORTEST_HISTORY + random.nextInt(APART); i < course.size(); i += APART / 2 + random.nextInt(APART)) {
            int way = way(figures, i);
            if (way == UNCLEAR || !CaseFinder.sound(exercise(), course, figures, i)) continue;
            cases.add(ReplayCase.question(exercise(), course, i, SPAN, CHOICES, CHOICES.get(1 - way).id(), hint(figures, i, way), way));
        }
        return cases;
    }

    static final int UNCLEAR = 9;

    /** 1 up, 0 sideways, -1 down, {@link #UNCLEAR} for what nobody could tell. */
    static int way(CourseFigures figures, int i) {
        CourseFigures.Slope line = figures.slope(i, SPAN);
        double usual = figures.usualRange(i) / figures.close(i) * 100;
        double end = figures.average(i, SPAN) * (1 + line.move() / 100 / 2);
        double span = (figures.highest(i, SPAN) / figures.lowest(i, SPAN) - 1) * 100;
        if (Math.abs(line.move()) >= Math.max(8, 3 * usual) && line.fit() >= 0.7 && Math.abs(figures.close(i) / end - 1) * 100 <= 2 * usual) {
            return line.move() > 0 ? 1 : -1;
        }
        // Fallen and recovered is not sideways, and neither is a price that is on its way somewhere right now.
        return Math.abs(line.move()) <= Math.max(2.5, usual) && line.fit() <= 0.15 && span <= 9 * usual
                && figures.swings(i, SPAN) >= SWINGS && Math.abs(figures.slope(i, SPAN / 3).move()) <= 2.5 * usual ? 0 : UNCLEAR;
    }

    private static String hint(CourseFigures figures, int i, int way) {
        if (way == 0) {
            double shown = 100 / figures.close(i);
            return "Seitwärts: Der Kurs pendelte " + SPAN + " Tage lang zwischen " + Math.round(figures.lowest(i, SPAN) * shown) + " und "
                    + Math.round(figures.highest(i, SPAN) * shown) + " und kam nicht vom Fleck.";
        }
        int beyond = 0;
        for (int k = i - SPAN + 1; k <= i; k++) if (way > 0 == figures.close(k) > figures.average(k, 20)) beyond++;
        return (way > 0 ? "Aufwärts: Der Kurs stieg in " : "Abwärts: Der Kurs fiel in ") + SPAN + " Tagen um "
                + ReplayWords.percent(figures.change(i, SPAN - 1)) + " und schloss an " + beyond + " davon " + (way > 0 ? "über" : "unter")
                + " seiner 20-Tage-Linie.";
    }
}
