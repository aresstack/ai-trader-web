package com.aresstack.aitrader.application.trading.desk;

import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.data.Bar;
import com.aresstack.aitrader.domain.trading.data.BarSeries;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

/**
 * Daily bars for looking back over years. A source answers a range it finds too long with weekly
 * bars and does not say so; the range is then asked for again, shorter, until real days come back.
 */
public final class PastBars {
    private static final int[] SHORTER_YEARS = {5, 3, 1};
    private static final int FEWEST = 8;

    private PastBars() {
    }

    /**
     * Blocking; call from a worker.
     *
     * @return the daily bars from {@code from} on or from the earliest day the source gives them for;
     *         empty bars when there are none
     */
    public static BarSeries daily(TradingData data, Listing listing, LocalDate from, LocalDate today) {
        BarSeries bars = data.bars(listing, new HistoryRequest(from, AggregationPeriod.ONE_DAY));
        for (int years : SHORTER_YEARS) {
            if (!coarse(bars)) return bars;
            LocalDate later = today.minusYears(years);
            if (later.isAfter(from)) bars = data.bars(listing, new HistoryRequest(later, AggregationPeriod.ONE_DAY));
        }
        if (!coarse(bars)) return bars;
        return new BarSeries(bars.listing(), bars.period(), bars.zone(), List.of(), bars.source(), bars.quality(), bars.loadedAt(), bars.gaps());
    }

    /** No two bars closer than four and a half days: these are weeks, however seldom a security trades. */
    static boolean coarse(BarSeries series) {
        List<Bar> bars = series.bars();
        if (bars.size() < FEWEST) return false;
        for (int i = 1; i < bars.size(); i++) {
            if (Duration.between(bars.get(i - 1).candle().time(), bars.get(i).candle().time()).toHours() < 108) return false;
        }
        return true;
    }
}
