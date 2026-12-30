package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.research.history.DailyBar;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * How far a price moved in one trading session, close against the close before.
 *
 * @param session  the trading day
 * @param previous the trading day whose close is the base
 * @param percent  change in percent
 */
public record SessionMove(LocalDate session, LocalDate previous, double percent) {
    /** Sessions that say what is usual: about a quarter of a year. */
    static final int USUAL_SESSIONS = 60;
    private static final int USUAL_MINIMUM = 15;

    /** The newest session of the series. */
    public static Optional<SessionMove> last(List<DailyBar> bars) {
        return at(bars, bars.size() - 1);
    }

    /** The move of the newest session up to a day; empty when the series does not reach that far back. */
    public static Optional<SessionMove> on(List<DailyBar> bars, LocalDate day) {
        for (int i = bars.size() - 1; i > 0; i--) {
            if (bars.get(i).session().isAfter(day)) continue;
            return at(bars, i);
        }
        return Optional.empty();
    }

    static Optional<SessionMove> at(List<DailyBar> bars, int index) {
        if (index < 1 || index >= bars.size()) return Optional.empty();
        OptionalDouble percent = percent(bars.get(index - 1).close(), bars.get(index).close());
        if (percent.isEmpty()) return Optional.empty();
        return Optional.of(new SessionMove(bars.get(index).session(), bars.get(index - 1).session(), percent.getAsDouble()));
    }

    public static OptionalDouble percent(BigDecimal from, BigDecimal to) {
        if (from == null || to == null || from.signum() <= 0) return OptionalDouble.empty();
        return OptionalDouble.of((to.doubleValue() / from.doubleValue() - 1) * 100);
    }

    /**
     * The move that is usual on a day without news: the median of the absolute daily moves of the last
     * {@value #USUAL_SESSIONS} sessions before the newest one, so the day in question does not shift its
     * own yardstick. Empty for a series too short to say.
     */
    public static OptionalDouble usual(List<DailyBar> bars) {
        List<Double> moves = new ArrayList<>();
        for (int i = Math.max(1, bars.size() - 1 - USUAL_SESSIONS); i < bars.size() - 1; i++) {
            percent(bars.get(i - 1).close(), bars.get(i).close()).ifPresent(value -> moves.add(Math.abs(value)));
        }
        return moves.size() < USUAL_MINIMUM ? OptionalDouble.empty() : OptionalDouble.of(median(moves));
    }

    static double median(List<Double> values) {
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int middle = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(middle) : (sorted.get(middle - 1) + sorted.get(middle)) / 2;
    }
}
