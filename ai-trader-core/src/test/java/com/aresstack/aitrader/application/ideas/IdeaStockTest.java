package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.EVENING;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.bar;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.sessions;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdeaStockTest {
    /** Days around 100 with these distances from low to high. */
    private static IdeaStock moving(double... ranges) {
        List<LocalDate> days = sessions(TODAY, ranges.length);
        List<DailyBar> bars = new ArrayList<>();
        for (int i = 0; i < ranges.length; i++) bars.add(bar(days.get(i), 100, 100 + ranges[i] / 2, 100 - ranges[i] / 2, 100));
        return IdeaStock.of(share("A", "Chemie"), bars, true, EVENING);
    }

    @Test void theUsualDayBeginsWithTheAverageOfTheFirstFortnightAndFollowsSlowly() {
        double[] ranges = new double[15];
        for (int i = 0; i < 14; i++) ranges[i] = i + 1;
        ranges[14] = 21.5;
        double[] first = java.util.Arrays.copyOf(ranges, 14);
        assertEquals(7.5, moving(first).usualDay().orElseThrow(), 1e-9);
        assertEquals(7.5 + (21.5 - 7.5) / 14, moving(ranges).usualDay().orElseThrow(), 1e-9);
        assertTrue(moving(java.util.Arrays.copyOf(ranges, 13)).usualDay().isEmpty(), "too short a history");
    }
}
