package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.evidence.ExpectedFluctuation;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.strategy.ReviewCosts;
import com.aresstack.aitrader.domain.trading.strategy.ReviewRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The daily bars of a review as arrays, and which of them it may trade on. */
final class PastMarket {
    /** Fewer trading days than this say nothing about a strategy. */
    static final int FEWEST_DAYS = 60;
    /**
     * Trading days the rules get before the first purchase counts, as far as there are that many:
     * holding must not start months before the strategies can say anything.
     */
    static final int WARM_UP = 60;

    final BarSeries series;
    final List<Candle> bars;
    final int n;
    /** The first day something may be bought. */
    final int first;
    final double[] open;
    final double[] high;
    final double[] low;
    final double[] close;
    final Map<Instant, Integer> byClose = new HashMap<>();
    private final Map<Instant, Integer> byOpen = new HashMap<>();
    final Instant asOf;
    final TradingCalendar calendar;
    final ReviewCosts costs;
    private float[] expected;

    PastMarket(ReviewRequest request) {
        BarSeries given = request.daily();
        calendar = request.calendar() != null ? request.calendar() : TradingCalendar.weekdays(given.zone(), LocalTime.MIN, LocalTime.MAX, null);
        costs = request.costs();
        List<Candle> closed = given.closedCandles().stream().filter(candle -> candle.close() != null && candle.close().signum() > 0).toList();
        // A day that is over counts at once, and prices of yesterday are good enough to look back with.
        Instant end = closed.isEmpty() ? request.asOf() : closed.get(closed.size() - 1).time().plus(BarSeries.nominal(given.period()));
        asOf = end.isAfter(request.asOf()) ? end : request.asOf();
        series = BarSeries.ofClosed(given.listing(), given.period(), given.zone(), closed, given.source(),
                given.quality().fresh() ? given.quality() : DataQuality.DELAYED, given.loadedAt());
        bars = closed;
        n = bars.size();
        open = new double[n];
        high = new double[n];
        low = new double[n];
        close = new double[n];
        Instant[] closes = Run.closeTimes(bars, series);
        int from = n;
        for (int i = 0; i < n; i++) {
            Candle bar = bars.get(i);
            close[i] = bar.close().doubleValue();
            open[i] = bar.open() == null || bar.open().signum() <= 0 ? close[i] : bar.open().doubleValue();
            high[i] = bar.high() == null ? Math.max(open[i], close[i]) : bar.high().doubleValue();
            low[i] = bar.low() == null || bar.low().signum() <= 0 ? Math.min(open[i], close[i]) : bar.low().doubleValue();
            byClose.put(closes[i], i);
            byOpen.put(bar.time(), i);
            if (from == n && !day(i).isBefore(request.from())) from = i;
        }
        first = Math.max(from, Math.max(0, Math.min(WARM_UP, n - FEWEST_DAYS)));
    }

    /** Days something may be bought on. */
    int days() {
        return n - first;
    }

    LocalDate day(int i) {
        return calendar.dayOf(bars.get(i).time());
    }

    Instant at(int i) {
        return bars.get(i).time();
    }

    /** The day that began at a moment {@link #at} has named. */
    int bar(Instant at) {
        return byOpen.get(at);
    }

    /** How much the share was expected to fluctuate at the close of a day; NaN for the first weeks. */
    double expected(int i) {
        if (expected == null) {
            float[] prices = new float[n];
            for (int k = 0; k < n; k++) prices[k] = (float) close[k];
            expected = ExpectedFluctuation.of(prices);
        }
        return expected[i];
    }

    /** What simply holding has brought at the close of every day it may trade on, 1 for the money put in. */
    double[] hold() {
        double[] hold = new double[days()];
        for (int i = 0; i < hold.length; i++) hold[i] = 1 + costs.result(open[first], close[first + i]) / 100;
        return hold;
    }
}
