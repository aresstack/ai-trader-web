package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.PullbackPlan;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;
import com.aresstack.aitrader.domain.pullback.PullbackTrend.Turn;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Reads from the prices whether a fall goes on, where it could end and what an entry would look like. */
final class TrendReader {
    static final int RANGE_SESSIONS = 14;
    private static final int VOLUME_SESSIONS = 50;
    private static final int SUPPORT_SESSIONS = 250;
    /** Bars on each side of a low that have to lie higher. */
    private static final int SWING = 3;
    /** The furthest a support may lie below the price to matter, as a share. */
    private static final double NEAR = 0.08;
    /** Sessions without a new low after which the price has steadied. */
    private static final int QUIET = 2;

    private TrendReader() {
    }

    /** @param running whether the newest bar is a day that is still traded; its volume then says little */
    static PullbackTrend read(PriceBars bars, Fall fall, boolean running) {
        int to = fall.to();
        int low = fall.from() + 1;
        for (int i = low + 1; i <= to; i++) if (bars.low(i) < bars.low(low)) low = i;
        double range = bars.range(to, RANGE_SESSIONS);
        Support support = support(bars, to, low, range);
        double slow = bars.average(to, PriceBars.SLOW);
        double middle = bars.average(to, 50);
        double usual = bars.usualVolume(fall.worst(), VOLUME_SESSIONS);
        boolean known = usual > 0 && bars.volume(fall.worst()) > 0 && !(running && fall.worst() == to);
        return new PullbackTrend(turn(bars, low, to), bars.low(low), bars.day(low), to - low, bars.high(to), number(slow), number(middle),
                support == null ? null : support.price, support == null ? 0 : support.lows, range, known ? bars.volume(fall.worst()) / usual : null);
    }

    private static Double number(double value) {
        return Double.isNaN(value) ? null : value;
    }

    /**
     * The first close above the high of the day before it, from the day of the low on; -1 without one. It holds as
     * long as no later close gives back more than half of that day.
     */
    static int turned(PriceBars bars, int low, int to) {
        for (int i = Math.max(1, low); i <= to; i++) {
            if (bars.close(i) <= bars.high(i - 1)) continue;
            boolean holds = true;
            for (int k = i + 1; k <= to && holds; k++) holds = bars.close(k) >= (bars.low(i) + bars.high(i)) / 2;
            if (holds) return i;
        }
        return -1;
    }

    private static Turn turn(PriceBars bars, int low, int to) {
        if (turned(bars, low, to) > 0) return Turn.TURNED;
        if (to - low >= QUIET) return Turn.STEADYING;
        if (to - low == 1 && bars.close(to) > bars.close(low)) return Turn.STEADYING;
        // On the day of the low itself: far more than half of the loss of the day has been won back.
        double top = Math.max(bars.high(to), low > 0 ? bars.close(low - 1) : bars.high(to));
        boolean recovered = low == to && top > bars.low(to) && (bars.close(to) - bars.low(to)) / (top - bars.low(to)) >= 0.5;
        return recovered ? Turn.STEADYING : Turn.FALLING;
    }

    private record Support(double price, int lows) { }

    /** The nearest price at or below the current one where the stock has turned before. */
    private static Support support(PriceBars bars, int to, int low, double range) {
        int from = Math.max(0, to - SUPPORT_SESSIONS);
        double price = bars.close(to);
        double width = Math.max(range / 2, price * 0.005);
        List<Double> lows = new ArrayList<>();
        // The low of this very fall says nothing about earlier buyers.
        for (int i = from + SWING; i < low - SWING; i++) if (swing(bars, i)) lows.add(bars.low(i));
        lows.sort(Comparator.naturalOrder());
        Support best = null;
        for (int i = 0; i < lows.size(); i++) {
            double sum = 0;
            int count = 0;
            for (int k = i; k < lows.size() && lows.get(k) - lows.get(i) <= width; k++) {
                sum += lows.get(k);
                count++;
            }
            double middle = sum / count;
            boolean lowest = i == 0;
            if (count < 2 && !lowest || middle > price + range / 4 || middle < price * (1 - NEAR)) continue;
            if (best == null || middle > best.price + width || count > best.lows) best = new Support(middle, count);
        }
        return best;
    }

    /** Lower than the bars on both sides; a price that is met twice in a row counts at its first day. */
    private static boolean swing(PriceBars bars, int index) {
        for (int k = 1; k <= SWING; k++) if (bars.low(index) >= bars.low(index - k) || bars.low(index) > bars.low(index + k)) return false;
        return true;
    }

    /** Entry, stop and what to wait for; null when the prices move too little or too much for a sensible one. */
    static PullbackPlan plan(PriceBars bars, PullbackTrend trend, String currency) {
        int to = bars.last();
        double price = bars.close(to);
        double range = trend.range();
        if (range <= 0 || price <= 0 || range > price * 0.25) return null;
        double floor = trend.support() == null ? trend.low() : Math.min(trend.low(), trend.support());
        double high = switch (trend.turn()) {
            case TURNED, STEADYING -> price;
            case FALLING -> trend.support() == null || trend.support() > price ? Math.min(price, trend.low() + range / 2) : trend.support() + range / 2;
        };
        double low = switch (trend.turn()) {
            case TURNED, STEADYING -> Math.max(trend.low() + range / 4, price - range / 2);
            case FALLING -> trend.support() == null || trend.support() > price ? trend.low() : trend.support();
        };
        if (low >= high) low = Math.max(floor, high - range / 2);
        // Below every low that has held, and never so near that a usual day reaches it.
        double stop = Math.min(floor - range / 2, low - range);
        if (stop <= 0 || low <= stop) return null;
        int lowBar = bars.at(trend.lowDay());
        int since = turned(bars, lowBar, to);
        String wait = since > 0 ? "Das Zeichen ist da: am " + PullbackText.day(bars.day(since)) + " schloss der Kurs über dem Hoch des Vortags."
                : "Auf einen Schluss über " + PullbackText.price(trend.previousHigh(), currency) + " warten, dem Hoch vom " + PullbackText.day(bars.day(to));
        return new PullbackPlan(low, high, stop, trend.previousHigh(), wait);
    }
}
