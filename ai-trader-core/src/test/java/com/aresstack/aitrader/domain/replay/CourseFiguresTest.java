package com.aresstack.aitrader.domain.replay;

import com.aresstack.aitrader.application.replay.InventedCourses;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleBiFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseFiguresTest {
    @Test void noFigureLooksAhead() {
        InventedCourses library = new InventedCourses(Courses.cast(1));
        List<ReplayBar> bars = library.course(library.entries().get(0)).orElseThrow().bars();
        CourseFigures whole = CourseFigures.of(bars);
        List<ToDoubleBiFunction<CourseFigures, Integer>> figures = List.of(CourseFigures::usualRange, CourseFigures::range, CourseFigures::turnover,
                CourseFigures::closedAt, (all, i) -> all.average(i, 50), (all, i) -> all.highest(i, 60), (all, i) -> all.lowest(i, 60),
                (all, i) -> all.lowestDay(i, 25), (all, i) -> all.change(i, 20), (all, i) -> all.slope(i, 60).move(), (all, i) -> all.slope(i, 60).fit(),
                (all, i) -> all.lastLow(i, 30));
        for (int i = 220; i < bars.size(); i += 97) {
            CourseFigures known = CourseFigures.of(new ArrayList<>(bars.subList(0, i + 1)));
            for (var figure : figures) assertEquals(figure.applyAsDouble(known, i), figure.applyAsDouble(whole, i), 1e-6);
        }
    }

    @Test void aLineThroughAStraightRiseFitsPerfectly() {
        List<ReplayBar> bars = new ArrayList<>();
        for (int i = 0; i < 30; i++) bars.add(new ReplayBar(Courses.FIRST.plusDays(i), 100 + i, 100 + i, 100 + i, 100 + i, 0));
        CourseFigures.Slope slope = CourseFigures.of(bars).slope(29, 30);
        assertEquals(29, slope.move(), 1e-6);
        assertEquals(1, slope.fit(), 1e-9);
        assertTrue(Double.isNaN(CourseFigures.of(bars).turnover(29)), "no turnover stated");
        assertTrue(Double.isNaN(CourseFigures.of(bars).average(29, 50)), "too short");
    }

    @Test void theLastLowIsTheOneOfTheLatestPullback() {
        double[][] days = new double[30][];
        double[] lows = {49, 48, 47, 46, 45, 46, 47, 48, 49, 50, 51, 52, 51, 50.5, 50, 51, 52, 53, 54, 55};
        for (int i = 0; i < days.length; i++) {
            double low = lows[Math.min(i, lows.length - 1)];
            days[i] = new double[] {low + 0.5, low + 1, low, low + 0.7};
        }
        CourseFigures figures = CourseFigures.of(Courses.after(days).bars());
        assertEquals(50, figures.lastLow(150 + 19, 30), 1e-9);
    }
}
