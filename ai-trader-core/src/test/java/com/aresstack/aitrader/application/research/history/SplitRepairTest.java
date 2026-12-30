package com.aresstack.aitrader.application.research.history;

import com.aresstack.aitrader.application.research.history.SplitRepair.Result;
import com.aresstack.aitrader.application.research.history.SplitRepair.Split;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Told from a crash by the prices alone; all prices invented. */
class SplitRepairTest {
    private static final LocalDate START = LocalDate.of(2031, 1, 1);
    /** The day in question is the thirty-first one. */
    private static final int EVENT = 30;
    private static final LocalDate DAY = START.plusDays(EVENT);

    private static DailyBar bar(int day, double open, double high, double low, double close, Integer volume) {
        return new DailyBar(START.plusDays(day), BigDecimal.valueOf(open), BigDecimal.valueOf(high), BigDecimal.valueOf(low), BigDecimal.valueOf(close),
                volume == null ? null : BigDecimal.valueOf(volume));
    }

    /** Thirty quiet days at a price and a volume, the day in question, then as many days near its close. */
    private static List<DailyBar> course(double before, Integer usual, DailyBar event, int after) {
        List<DailyBar> bars = new ArrayList<>();
        for (int day = 0; day < EVENT; day++) bars.add(bar(day, before, before * 1.01, before * 0.99, before, usual));
        bars.add(event);
        double price = event.close().doubleValue();
        for (int day = 1; day <= after; day++) bars.add(bar(EVENT + day, price, price * 1.01, price * 0.99, price * 1.005, usual));
        return bars;
    }

    private static Result repair(List<DailyBar> bars) {
        return SplitRepair.of(bars, LocalDate.MAX);
    }

    private static void assertNumber(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), actual + " instead of " + expected);
    }

    @Test void theDaysBeforeAreGivenInNewShares() {
        List<DailyBar> bars = course(400, 1_000, bar(EVENT, 101, 103, 99, 102, 4_500), 5);
        Result result = repair(bars);
        assertEquals(List.of(new Split(DAY, 4, 1)), result.splits());
        assertEquals("4 : 1", result.splits().get(0).ratio());
        DailyBar before = result.bars().get(EVENT - 1);
        assertNumber("100", before.close());
        assertNumber("101", before.high());
        assertNumber("99", before.low());
        assertNumber("4000", before.volume());
        assertNumber("100", result.bars().get(0).open());
        assertEquals(bars.subList(EVENT, bars.size()), result.bars().subList(EVENT, bars.size()), "the days since are as they were");
        assertEquals(List.of(), repair(result.bars()).splits(), "nothing is worked in twice");
    }

    @Test void sharesPutTogetherAreASplitToo() {
        Result result = repair(course(0.9, 100_000, bar(EVENT, 9.1, 9.3, 8.9, 9.0, 11_000), 5));
        assertEquals(List.of(new Split(DAY, 1, 10)), result.splits());
        assertEquals("1 : 10", result.splits().get(0).ratio());
        assertNumber("9", result.bars().get(EVENT - 1).close());
        assertNumber("10000", result.bars().get(0).volume());
    }

    @Test void twoSplitsAddUp() {
        List<DailyBar> bars = course(400, 1_000, bar(EVENT, 200, 202, 198, 200, 2_000), 40);
        double price = bars.get(bars.size() - 1).close().doubleValue();
        bars.add(bar(EVENT + 41, price / 5, price / 5, price / 5, price / 5, 5_000));
        Result result = repair(bars);
        assertEquals(List.of(new Split(DAY, 2, 1), new Split(START.plusDays(EVENT + 41), 5, 1)), result.splits());
        assertNumber("40", result.bars().get(0).close());
        assertNumber("10000", result.bars().get(0).volume());
        assertNumber("40", result.bars().get(EVENT).close());
    }

    @Test void aCrashStaysACrash() {
        // Halved overnight, but traded twenty times as much.
        assertCrash(course(100, 1_000, bar(EVENT, 50, 51, 49, 50, 20_000), 5));
        // Halved, on a wild day.
        assertCrash(course(100, 1_000, bar(EVENT, 50, 55, 44, 50, 3_000), 5));
        // Halved over the day, not overnight.
        assertCrash(course(100, 1_000, bar(EVENT, 98, 98, 50, 50, 3_000), 5));
        // No round ratio.
        assertCrash(course(100, 1_000, bar(EVENT, 40, 41, 39, 40, 2_500), 5));
        // Less than a half: many companies have lost that in a night.
        assertCrash(course(100, 1_000, bar(EVENT, 66.7, 67, 66, 66.7, 1_500), 5));
        // Opens where a split would put it and closes elsewhere.
        assertCrash(course(100, 1_000, bar(EVENT, 50, 50, 45.4, 45.4, 2_000), 5));
    }

    /** A bidder offers twice the price: the day is quiet, but everybody sells. */
    @Test void aTakeoverIsNoMergerOfShares() {
        assertCrash(course(10, 1_000, bar(EVENT, 20, 20.1, 19.9, 20, 30_000), 5));
        assertCrash(course(10, 1_000, bar(EVENT, 20, 20.1, 19.9, 20, 1_500), 5));
        assertCrash(course(10, null, bar(EVENT, 20, 20.1, 19.9, 20, null), 5));
    }

    private static void assertCrash(List<DailyBar> bars) {
        Result result = repair(bars);
        assertTrue(result.splits().isEmpty(), () -> result.splits().toString());
        assertSame(bars, result.bars());
    }

    @Test void withoutVolumesOnlyClearRatiosCount() {
        assertCrash(course(100, null, bar(EVENT, 50, 51, 49, 50, null), 5));
        assertEquals(3, repair(course(90, null, bar(EVENT, 30, 30.5, 29.5, 30, null), 5)).splits().get(0).newShares());
        assertEquals(null, repair(course(90, null, bar(EVENT, 30, 30.5, 29.5, 30, null), 5)).bars().get(0).volume());
    }

    @Test void theRunningDayIsNotJudged() {
        List<DailyBar> bars = course(400, 1_000, bar(EVENT, 100, 100.5, 99.5, 100, 40), 0);
        assertTrue(SplitRepair.of(bars, DAY.minusDays(1)).splits().isEmpty());
        assertEquals(1, SplitRepair.of(bars, DAY).splits().size());
    }

    @Test void aSingleWrongDayIsNoSplit() {
        List<DailyBar> bars = course(100, 1_000, bar(EVENT, 10, 10, 10, 10, 1_000), 0);
        for (int day = 1; day < 5; day++) bars.add(bar(EVENT + day, 100, 101, 99, 100, 1_000));
        assertCrash(bars);
    }

    @Test void aPennyThatDoublesHasOnlyMadeOneStep() {
        assertCrash(course(0.02, 1_000, bar(EVENT, 0.01, 0.01, 0.01, 0.01, 1_000), 5));
        assertCrash(course(0.1, 1_000, bar(EVENT, 0.2, 0.2, 0.2, 0.2, 300), 5));
    }

    @Test void theDaysStatedAgainAreBroughtToTheSharesOfTheStoredOnes() {
        // So much is traded on the first day that nobody could tell it from a crash; the stored days know better.
        List<DailyBar> raw = course(400, 1_000, bar(EVENT, 100, 101, 99, 100, 90_000), 2);
        List<DailyBar> stored = new Result(raw.subList(0, EVENT + 2), List.of()).with(new Split(DAY, 4, 1)).bars();
        List<DailyBar> fresh = SplitRepair.again(stored, raw.subList(EVENT - 4, raw.size()));
        assertEquals(raw.size() - EVENT + 4, fresh.size());
        assertEquals(raw.get(EVENT - 4).session(), fresh.get(0).session());
        assertNumber("100", fresh.get(0).close());
        assertNumber("4000", fresh.get(3).volume());
        assertEquals(raw.subList(EVENT, raw.size()), fresh.subList(4, fresh.size()));
        assertEquals(List.of(), SplitRepair.again(stored, List.of()));
    }

    @Test void daysTheSourceHasRepairedItselfStayAsStated() {
        List<DailyBar> raw = course(400, 1_000, bar(EVENT, 100, 101, 99, 100, 4_000), 2);
        List<DailyBar> adjusted = repair(raw).bars().subList(EVENT - 4, raw.size());
        assertSame(adjusted, SplitRepair.again(raw.subList(0, EVENT), adjusted));
        // Prices of something else are no split either.
        List<DailyBar> other = course(37, 1_000, bar(EVENT, 100, 101, 99, 100, 4_000), 2);
        assertSame(other, SplitRepair.again(raw, other));
    }

    @Test void twoStatementsOfOneCloseGiveTheRatio() {
        assertEquals(Optional.of(new Split(DAY, 4, 1)), between("400", "100"));
        assertEquals(Optional.of(new Split(DAY, 1, 10)), between("0.91", "9.1"));
        assertEquals(Optional.of(new Split(DAY, 3, 2)), between("100", "66.67"));
        assertEquals(Optional.empty(), between("100", "100"));
        assertEquals(Optional.empty(), between("100", "52"));
        assertEquals(Optional.empty(), between("100", "0"));
        assertEquals(Optional.empty(), between("10000", "100"), "pence and pounds are no split");
    }

    private static Optional<Split> between(String inOldShares, String inNewShares) {
        return SplitRepair.between(DAY, new BigDecimal(inOldShares), new BigDecimal(inNewShares));
    }
}
