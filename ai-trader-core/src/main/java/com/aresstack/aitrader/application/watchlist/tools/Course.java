package com.aresstack.aitrader.application.watchlist.tools;

import com.aresstack.aitrader.application.watchlist.WatchFigures;
import com.aresstack.aitrader.application.watchlist.Watched;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;

/** Where a value comes from: what its closes of the last four weeks say about the price now. */
final class Course {
    private Course() {
    }

    /** The change over the last four weeks in percent; empty while the daily prices are read and for a value that is not traded that long. */
    static OptionalDouble weeks(Watched value) {
        List<BigDecimal> closes = closes(value);
        if (closes.size() < WatchFigures.WEEKS || closes.getFirst().signum() <= 0) return OptionalDouble.empty();
        return OptionalDouble.of((closes.getLast().doubleValue() / closes.getFirst().doubleValue() - 1) * 100);
    }

    /** How far the price is below its highest close of these weeks, in percent; 0 at the top. */
    static OptionalDouble fallen(Watched value) {
        List<BigDecimal> closes = closes(value);
        BigDecimal top = closes.stream().max(Comparator.naturalOrder()).orElse(BigDecimal.ZERO);
        return top.signum() <= 0 ? OptionalDouble.empty() : OptionalDouble.of((1 - closes.getLast().doubleValue() / top.doubleValue()) * 100);
    }

    private static List<BigDecimal> closes(Watched value) {
        return value.figures() == null ? List.of() : value.figures().weeksWith(value.session(), value.last().orElse(null));
    }
}
