package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.domain.pullback.PullbackSpan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * How far a price came down over a span, as positions in its bars.
 *
 * @param from    bar whose close the fall is measured against
 * @param to      the newest bar
 * @param percent change in percent, splits taken out
 * @param raw     the same as the price list shows it, with a split still in it
 * @param worst   the bar with the largest loss in between
 */
record Fall(int from, int to, double percent, double raw, int worst) {
    /** A day that brought at least this share of the fall is one of its key days. */
    private static final double KEY = 0.3;
    static final int KEY_DAYS = 3;

    /** The change over the span up to the newest bar, whatever its sign; empty with too few bars. */
    static Optional<Fall> of(PriceBars bars, PullbackSpan span) {
        int to = bars.last();
        int from = span == PullbackSpan.HIGH ? to < 1 ? -1 : bars.highest(to) : to - span.sessions();
        // At a new high there is no fall; the day itself is measured so that the stock still has a figure.
        if (span == PullbackSpan.HIGH && from == to) from = to - 1;
        if (from < 0) return Optional.empty();
        int worst = to;
        for (int i = from + 1; i < to; i++) if (bars.change(i - 1, i) < bars.change(worst - 1, worst)) worst = i;
        double percent = bars.change(from, to) * 100;
        double raw = (bars.rawClose(to) / bars.rawClose(from) - 1) * 100;
        return Optional.of(new Fall(from, to, percent, raw, worst));
    }

    double worstPercent(PriceBars bars) {
        return bars.change(worst - 1, worst) * 100;
    }

    /** The days that carry the fall, the heaviest first: news of these days can have caused it. */
    List<Integer> keyDays(PriceBars bars) {
        List<Integer> falling = new ArrayList<>();
        for (int i = from + 1; i <= to; i++) if (bars.change(i - 1, i) < 0) falling.add(i);
        falling.sort(Comparator.comparingDouble(i -> bars.change(i - 1, i)));
        List<Integer> heavy = falling.stream().filter(i -> bars.change(i - 1, i) * 100 <= percent * KEY).limit(KEY_DAYS).toList();
        // A slow slide has no such day; then the worst ones are the best there is.
        if (!heavy.isEmpty()) return heavy;
        return falling.isEmpty() ? List.of(worst) : falling.stream().limit(KEY_DAYS).toList();
    }
}
