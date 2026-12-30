package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.evidence.PriceHistory.Dividend;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.evidence.Situation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class PriceHistoryTest {
    private static final LocalDate START = LocalDate.of(2026, 1, 5);

    private static DailyBar bar(int day, double open, double high, double low, double close, double volume) {
        return new DailyBar(START.plusDays(day), BigDecimal.valueOf(open), BigDecimal.valueOf(high), BigDecimal.valueOf(low),
                BigDecimal.valueOf(close), volume < 0 ? null : BigDecimal.valueOf(volume));
    }

    /** Forty calm days around the given price. */
    private static List<DailyBar> calm(int from, int days, double price, double volume) {
        List<DailyBar> bars = new ArrayList<>();
        for (int i = 0; i < days; i++) bars.add(bar(from + i, price, price * 1.01, price * 0.99, price * (1 + 0.002 * (i % 3)), volume));
        return bars;
    }

    private static PriceHistory history(List<DailyBar> bars, Dividend... dividends) {
        return PriceHistory.of("DEMO1", "Beispiel", Situation.Market.US, bars, LocalDate.MAX, List.of(dividends));
    }

    @Test void theRunningDayIsLeftOut() {
        List<DailyBar> bars = calm(0, 40, 50, 1000);
        PriceHistory history = PriceHistory.of("DEMO1", "", Situation.Market.US, bars, START.plusDays(39), List.of());
        assertEquals(39, history.size());
        assertEquals("DEMO1", history.name());
    }

    @Test void aSplitTheSourceForgotIsWorkedIntoTheOlderPrices() {
        List<DailyBar> bars = calm(0, 40, 400, 1000);
        bars.addAll(calm(40, 40, 100, 4000));
        PriceHistory history = history(bars);
        assertEquals(1, history.splits());
        assertEquals(100, history.close(39), 0.5);
        assertEquals(4000, history.volume(39), 1e-6);
        assertEquals(100, history.close(40), 0.5);
        assertEquals(4000, history.volume(40), 1e-6);
    }

    @Test void sharesPutTogetherAreRecognisedToo() {
        List<DailyBar> bars = calm(0, 40, 2, 100_000);
        bars.addAll(calm(40, 40, 20, 10_000));
        PriceHistory history = history(bars);
        assertEquals(1, history.splits());
        assertEquals(20, history.close(39), 0.1);
    }

    @Test void twoSplitsMultiply() {
        List<DailyBar> bars = calm(0, 40, 800, 1000);
        bars.addAll(calm(40, 40, 400, 2000));
        bars.addAll(calm(80, 40, 100, 8000));
        PriceHistory history = history(bars);
        assertEquals(2, history.splits());
        assertEquals(100, history.close(0), 0.5);
        assertEquals(8000, history.volume(0), 1e-6);
    }

    @Test void aCrashIsNoSplit() {
        List<DailyBar> bars = calm(0, 40, 100, 1000);
        // Half of the value is gone, but the day is wild and everybody sells.
        bars.add(bar(40, 50, 58, 41, 50, 30_000));
        bars.addAll(calm(41, 20, 50, 3000));
        PriceHistory history = history(bars);
        assertEquals(0, history.splits());
        assertEquals(100, history.close(39), 0.5);
    }

    @Test void anOrdinaryLossIsNoSplit() {
        List<DailyBar> bars = calm(0, 40, 100, 1000);
        bars.addAll(calm(40, 20, 70, 1000));
        assertEquals(0, history(bars).splits());
    }

    @Test void aKnownDividendIsNoLoss() {
        List<DailyBar> bars = calm(0, 3, 100, 1000);
        bars.add(bar(3, 96, 97, 95, 96, 1000));
        PriceHistory plain = history(bars);
        PriceHistory adjusted = history(bars, new Dividend(START.plusDays(3), 4, true));
        assertEquals(-4.4, (plain.close(3) / plain.close(2) - 1) * 100, 0.1);
        assertEquals(-0.4, (adjusted.close(3) / adjusted.close(2) - 1) * 100, 0.1);
        assertNotEquals(plain.stamp(), adjusted.stamp());
    }

    @Test void aDividendOnAClosedDayCountsOnTheNextTradingDay() {
        List<DailyBar> bars = calm(0, 3, 100, 1000);
        bars.add(bar(6, 96, 97, 95, 96, 1000));
        PriceHistory adjusted = history(bars, new Dividend(START.plusDays(4), 4, true));
        assertEquals(-0.4, (adjusted.close(3) / adjusted.close(2) - 1) * 100, 0.1);
    }

    /** The price falls when the dividend leaves the share, the money arrives days later. */
    @Test void theDayOfPaymentLeadsBackToTheDayThePriceFell() {
        List<DailyBar> bars = calm(0, 6, 100, 1000);
        bars.add(bar(6, 96, 97, 95, 96, 1000));
        bars.addAll(calm(7, 6, 96, 1000));
        PriceHistory adjusted = history(bars, new Dividend(START.plusDays(8), 4, false));
        assertEquals(-0.2, (adjusted.close(6) / adjusted.close(5) - 1) * 100, 0.3);
        assertEquals(0, (adjusted.close(8) / adjusted.close(7) - 1) * 100, 0.3);
        // No fall anywhere near: then nothing is known about it, and nothing is changed.
        PriceHistory unmatched = history(bars, new Dividend(START.plusDays(12), 4, false));
        assertEquals(100, unmatched.close(0), 1e-9);
    }

    @Test void aSingleWrongPriceIsDropped() {
        List<DailyBar> bars = calm(0, 10, 100, 1000);
        bars.add(bar(10, 10, 10, 10, 10, 1000));
        bars.addAll(calm(11, 10, 100, 1000));
        PriceHistory history = history(bars);
        assertEquals(20, history.size());
        assertEquals(0, history.splits());
    }

    @Test void daysWithoutTradeOrPricesAreDropped() {
        List<DailyBar> bars = new ArrayList<>(calm(0, 1, 100, 1000));
        bars.add(bar(1, 100, 100, 100, 100, 0));
        bars.add(bar(2, 0, 100, 100, 100, 10));
        bars.add(bar(3, 101, 102, 100, 101, -1));
        PriceHistory history = history(bars);
        assertEquals(2, history.size());
        assertEquals(Double.NaN, history.volume(1));
        assertEquals(0, history.candles().get(1).volume().signum());
    }

    @Test void theStampFollowsThePrices() {
        List<DailyBar> bars = calm(0, 10, 100, 1000);
        long stamp = history(bars).stamp();
        assertEquals(stamp, history(new ArrayList<>(bars)).stamp());
        bars.set(9, bar(9, 100, 101, 99, 100.5, 1000));
        assertNotEquals(stamp, history(bars).stamp());
    }
}
