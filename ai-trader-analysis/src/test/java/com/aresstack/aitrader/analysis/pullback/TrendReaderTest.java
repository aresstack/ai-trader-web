package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.pullback.PullbackPlan;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;
import com.aresstack.aitrader.domain.pullback.PullbackTrend.Turn;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TrendReaderTest {
    private static PullbackTrend read(PriceBars bars, PullbackSpan span) {
        return TrendReader.read(bars, Fall.of(bars, span).orElseThrow(), false);
    }

    private static PriceBars after(double... end) {
        double[] changes = new double[260];
        for (int i = 0; i < 250; i++) changes[i] = i % 2 == 0 ? 0.006 : -0.004;
        System.arraycopy(end, 0, changes, 260 - end.length, end.length);
        return PriceBars.of(Invented.bars(100, changes));
    }

    @Test void newLowsUntilTheEndAreAFallingKnife() {
        PriceBars bars = after(-0.03, -0.02, -0.03, -0.02);
        PullbackTrend trend = read(bars, PullbackSpan.WEEK);
        assertEquals(Turn.FALLING, trend.turn());
        assertEquals(0, trend.sessionsSince());
        PullbackPlan plan = TrendReader.plan(bars, trend, "USD");
        assertTrue(plan.stop() < plan.entryLow() && plan.entryLow() <= plan.entryHigh(), plan.toString());
        assertEquals(bars.high(bars.last()), plan.trigger(), 0.001);
        assertTrue(plan.waitFor().startsWith("Auf einen Schluss über "), plan.waitFor());
    }

    @Test void aCloseAboveTheHighOfTheDayBeforeIsATurn() {
        PriceBars bars = after(-0.04, -0.03, 0.05, 0.001);
        PullbackTrend trend = read(bars, PullbackSpan.WEEK);
        assertEquals(Turn.TURNED, trend.turn());
        assertEquals(2, trend.sessionsSince());
        assertTrue(TrendReader.plan(bars, trend, "USD").waitFor().startsWith("Das Zeichen ist da"));
    }

    @Test void aTurnThatDidNotHoldIsNone() {
        PriceBars bars = after(-0.04, -0.03, 0.05, -0.03, -0.012);
        assertEquals(Turn.STEADYING, read(bars, PullbackSpan.WEEK).turn(), "below the day of the turn again, but no new low");
        assertEquals(Turn.FALLING, read(after(-0.04, -0.03, 0.05, -0.05, -0.02), PullbackSpan.WEEK).turn());
    }

    @Test void aDayThatWinsBackMostOfItsLossSteadies() {
        List<DailyBar> bars = new ArrayList<>(Invented.bars(100, new double[260]));
        DailyBar last = bars.getLast();
        bars.set(259, Invented.bar(last.session(), 95, 98.5, 90, 97, 4_000_000));
        PullbackTrend hammer = read(PriceBars.of(bars), PullbackSpan.TODAY);
        assertEquals(Turn.STEADYING, hammer.turn());
        assertEquals(4, hammer.volumeRatio(), 0.01);
        bars.set(259, Invented.bar(last.session(), 95, 96, 90, 91, 4_000_000));
        assertEquals(Turn.FALLING, read(PriceBars.of(bars), PullbackSpan.TODAY).turn());
        assertNull(TrendReader.read(PriceBars.of(bars), Fall.of(PriceBars.of(bars), PullbackSpan.TODAY).orElseThrow(), true).volumeRatio(),
                "half a day's volume says nothing");
    }

    @Test void earlierLowsAtTheSamePriceAreASupport() {
        double[] changes = new double[300];
        for (int turn : new int[] {100, 160, 220}) {
            for (int i = 0; i < 8; i++) changes[turn + i] = -0.0125;
            for (int i = 8; i < 16; i++) changes[turn + i] = 0.01266;
        }
        for (int i = 293; i < 300; i++) changes[i] = -0.0125;
        PriceBars bars = PriceBars.of(Invented.bars(100, changes));
        PullbackTrend trend = read(bars, PullbackSpan.WEEK);
        assertNotNull(trend.support());
        assertEquals(3, trend.supportDays());
        assertEquals(90, trend.support(), 0.7);
        assertNull(read(PriceBars.of(Invented.bars(100, Invented.changes(30, 0.01, 0.0001, 5))), PullbackSpan.WEEK).support(), "a rising price has none below");
    }

    @Test void theStopIsNeverSoNearThatAUsualDayReachesIt() {
        for (int seed = 1; seed <= 40; seed++) {
            PriceBars bars = PriceBars.of(Invented.bars(100, Invented.changes(300, -0.0005, 0.015, seed)));
            PullbackTrend trend = read(bars, PullbackSpan.WEEK);
            PullbackPlan plan = TrendReader.plan(bars, trend, "USD");
            if (plan == null) continue;
            assertTrue(plan.entryLow() - plan.stop() >= trend.range() * 0.999, "seed " + seed + ": " + plan + " with a daily range of " + trend.range());
            assertTrue(plan.stop() < trend.low() && plan.entryLow() <= plan.entryHigh(), plan.toString());
            assertFalse(plan.waitFor().endsWith(".."), plan.waitFor());
        }
    }
}
