package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.pullback.PullbackCompanies.ExDividend;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PriceBarsTest {
    /** Splits the shares of a series at a bar: the prices from there on are divided, the volume grows. */
    private static List<DailyBar> split(List<DailyBar> bars, int at, double ratio, double rush) {
        List<DailyBar> result = new ArrayList<>(bars.subList(0, at));
        for (int i = at; i < bars.size(); i++) {
            DailyBar bar = bars.get(i);
            result.add(Invented.bar(bar.session(), bar.open().doubleValue() / ratio, bar.high().doubleValue() / ratio, bar.low().doubleValue() / ratio,
                    bar.close().doubleValue() / ratio, bar.volume().doubleValue() * ratio * (i == at ? rush : 1)));
        }
        return result;
    }

    @Test void aSplitIsTakenOutAndNamed() {
        double[] changes = Invented.changes(300, 0.0005, 0.01, 1);
        PriceBars bars = PriceBars.of(split(Invented.bars(200, changes), 298, 4, 1.2));
        assertEquals(1, bars.splits().size());
        assertEquals(4, bars.splits().getFirst().ratio());
        Fall fall = Fall.of(bars, PullbackSpan.THREE_DAYS).orElseThrow();
        assertTrue(Math.abs(fall.percent()) < 5, "without the split hardly anything happened: " + fall.percent());
        assertTrue(fall.raw() < -70, "the price list shows a quarter of the old price: " + fall.raw());
        PriceAdjustment adjustment = Adjustments.of(bars, fall, List.of(), "USD");
        assertEquals(PriceAdjustment.Kind.SPLIT, adjustment.kind());
        assertEquals("4 : 1", adjustment.detail());
        assertTrue(adjustment.explains(fall.raw()));
        assertEquals(bars.rawClose(290), bars.close(290) * 4, 0.01);
        assertEquals(bars.rawClose(299), bars.close(299), 0.0001);
    }

    @Test void aCompanyThatLosesHalfOfItsValueIsNoSplit() {
        double[] changes = Invented.changes(300, 0.0005, 0.01, 2);
        List<DailyBar> crash = split(Invented.bars(200, changes), 299, 2, 12);
        assertTrue(PriceBars.of(crash).splits().isEmpty(), "twelve times the volume is a rush, not a split");
        assertTrue(Fall.of(PriceBars.of(crash), PullbackSpan.TODAY).orElseThrow().percent() < -45);
    }

    @Test void sharesPutTogetherDoNotDistortTheAverages() {
        double[] changes = Invented.changes(300, 0, 0.01, 3);
        PriceBars bars = PriceBars.of(split(Invented.bars(2, changes), 250, 0.1, 1));
        assertEquals(1, bars.splits().size());
        assertEquals(bars.close(299), bars.average(299, PriceBars.SLOW), bars.close(299) * 0.4);
    }

    @Test void theRunningDayReplacesOrFollowsTheNewestBar() {
        PriceBars bars = PriceBars.of(Invented.bars(100, new double[30]));
        LocalDate last = bars.day(bars.last());
        PriceBars same = bars.with(new PriceBars.Running(last, 100, 100, 89, 90, 5, 0));
        assertEquals(bars.size(), same.size());
        assertEquals(90, same.close(same.last()), 0.001);
        assertEquals(100, bars.close(bars.last()), 0.001, "the stored bars stay as they are");
        PriceBars next = bars.with(new PriceBars.Running(last.plusDays(3), 0, 0, 0, 95, 5, 100));
        assertEquals(bars.size() + 1, next.size());
        assertEquals(-5, Fall.of(next, PullbackSpan.TODAY).orElseThrow().percent(), 0.01);
        assertSame(bars, bars.with(new PriceBars.Running(last.minusDays(1), 1, 1, 1, 1, 1, 1)), "an old price changes nothing");
        PriceBars split = bars.with(new PriceBars.Running(last.plusDays(3), 25, 25, 24, 24.8, 5, 25));
        assertEquals(1, split.splits().size(), "the exchange states yesterday's close in today's shares");
        assertEquals(-0.8, Fall.of(split, PullbackSpan.TODAY).orElseThrow().percent(), 0.01);
    }

    @Test void theYearsHighAndTheWorstDayAreFound() {
        double[] changes = new double[300];
        changes[250] = 0.2;
        changes[280] = -0.05;
        changes[290] = -0.12;
        PriceBars bars = PriceBars.of(Invented.bars(100, changes));
        Fall fall = Fall.of(bars, PullbackSpan.HIGH).orElseThrow();
        assertEquals(279, fall.from(), "the newest of equal highs");
        assertEquals(290, fall.worst());
        assertEquals((0.95 * 0.88 - 1) * 100, fall.percent(), 0.01);
        assertEquals(List.of(290), fall.keyDays(bars).subList(0, 1));
        assertEquals(fall.percent() / 100, bars.belowHigh(299), 0.0001);
        assertEquals(0, bars.belowHigh(279), 0.0001);
        assertTrue(Fall.of(PriceBars.of(Invented.bars(100, 0)), PullbackSpan.TODAY).isEmpty());
    }

    @Test void aSlowSlideHasItsWorstDaysAsKeyDays() {
        double[] changes = new double[40];
        for (int i = 20; i < 40; i++) changes[i] = -0.01 - i * 0.0001;
        PriceBars bars = PriceBars.of(Invented.bars(100, changes));
        assertEquals(List.of(39, 38, 37), Fall.of(bars, PullbackSpan.MONTH).orElseThrow().keyDays(bars));
    }

    @Test void aDividendCountsOnlyWhenThePriceShowsIt() {
        List<DailyBar> bars = new ArrayList<>(Invented.bars(100, new double[30]));
        LocalDate ex = bars.get(29).session();
        bars.set(29, Invented.bar(ex, 95, 95.5, 94.8, 95.2, 1_000_000));
        PriceBars paid = PriceBars.of(bars);
        Fall fall = Fall.of(paid, PullbackSpan.TODAY).orElseThrow();
        List<ExDividend> dividend = List.of(new ExDividend(ex, 4.5, "EUR", "Demo", ""));
        PriceAdjustment adjustment = Adjustments.of(paid, fall, dividend, "EUR");
        assertEquals(-4.5, adjustment.percent(), 0.01);
        assertTrue(adjustment.explains(fall.percent()));
        assertTrue(adjustment.certain());
        assertEquals("4,50 € je Aktie", adjustment.detail());

        PriceBars corrected = PriceBars.of(Invented.bars(100, new double[30]));
        assertNull(Adjustments.of(corrected, Fall.of(corrected, PullbackSpan.TODAY).orElseThrow(), dividend, "EUR"), "corrected prices show no gap");
        assertNull(Adjustments.of(paid, fall, List.of(new ExDividend(ex, 4.5, "USD", "Demo", "")), "EUR"), "another currency says nothing about this price");
        assertNull(Adjustments.of(paid, fall, List.of(new ExDividend(ex.minusDays(1), 4.5, "EUR", "Demo", "")), "EUR"));
    }
}
