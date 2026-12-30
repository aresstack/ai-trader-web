package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.reference.TrendHorizon;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.evidence.Situation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntToDoubleFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class TrendSubjectsTest {
    private static Map<String, List<Integer>> found(int days, IntToDoubleFunction close) {
        List<DailyBar> bars = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            BigDecimal value = BigDecimal.valueOf(close.applyAsDouble(i));
            bars.add(new DailyBar(LocalDate.of(2024, 1, 1).plusDays(i), value, value, value, value, BigDecimal.valueOf(1000)));
        }
        Map<String, List<Integer>> found = new TreeMap<>();
        new TrendSubjects().find(PriceHistory.of("DEMO", "", Situation.Market.US, bars, LocalDate.MAX, List.of()),
                (subject, index) -> found.computeIfAbsent(subject, key -> new ArrayList<>()).add(index));
        return found;
    }

    /** Nobody knows when a trend began that was there already when the prices begin. */
    @Test void aTrendFromBeforeTheFirstPriceIsNoBeginning() {
        assertEquals(Map.of(), found(400, i -> 100 + i * 0.1));
        assertEquals(Map.of(), found(400, i -> 200 - i * 0.1));
    }

    @Test void aTrendBeginsOnceUntilThePriceHasBeenOnTheOtherSide() {
        // Falls for a hundred days, then rises; one flat day in between does not make it begin anew.
        Map<String, List<Integer>> found = found(300, i -> i < 100 ? 200 - i * 0.2 : 180 + (i - 100) * 0.2 - (i == 160 ? 0.4 : 0));
        String up = TrendSubjects.of(TrendHorizon.SHORT, true);
        assertEquals(1, found.get(up).size(), found.toString());
        assertFalse(found.containsKey(TrendSubjects.of(TrendHorizon.SHORT, false)), found.toString());
        // The longer average needs longer to turn.
        assertEquals(1, found.get(TrendSubjects.of(TrendHorizon.MEDIUM, true)).size());
        assertEquals(true, found.get(TrendSubjects.of(TrendHorizon.MEDIUM, true)).getFirst() > found.get(up).getFirst());
    }

    @Test void afterACloseOnTheOtherSideItBeginsAgain() {
        Map<String, List<Integer>> found = found(400, i -> 100 + 10 * Math.sin(i / 25.0));
        List<Integer> up = found.get(TrendSubjects.of(TrendHorizon.SHORT, true)), down = found.get(TrendSubjects.of(TrendHorizon.SHORT, false));
        assertEquals(true, up.size() >= 2 && down.size() >= 2, found.toString());
        for (int k = 1; k < up.size(); k++) {
            int from = up.get(k - 1), to = up.get(k);
            assertEquals(1, down.stream().filter(day -> day > from && day < to).count(), found.toString());
        }
    }
}
