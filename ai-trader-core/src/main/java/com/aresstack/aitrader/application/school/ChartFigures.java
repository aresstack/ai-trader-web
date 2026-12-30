package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.school.Act;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.IntToDoubleFunction;
import java.util.function.ToDoubleFunction;

/**
 * Finds the place of what a lesson draws into a chart. A lesson only says "a support"; where one is depends on the
 * security and the day.
 */
public final class ChartFigures {
    public enum Shape {
        /** A price, drawn over the whole width. */
        LEVEL,
        /** A line through two spots, going on to the right. */
        LINE,
        /** One candle, from its high to its low. */
        CANDLE
    }

    public record Spot(Instant time, double price) {
    }

    /**
     * @param from the price of a level, the first spot of a line, the high of a candle
     * @param to   the second spot of a line, the low of a candle; the same as {@code from} for a level
     */
    public record Place(Shape shape, Spot from, Spot to) {
        private static Place level(Candle at, double price) {
            Spot spot = new Spot(at.time(), price);
            return new Place(Shape.LEVEL, spot, spot);
        }

        private static Place candle(Candle candle) {
            return new Place(Shape.CANDLE, new Spot(candle.time(), high(candle)), new Spot(candle.time(), low(candle)));
        }
    }

    /** Fewer candles make no figure. */
    private static final int FEWEST = 5;

    private ChartFigures() {
    }

    /**
     * @param candles what is to be seen of the chart, in the order of time
     * @return empty when the candles have no such place, e.g. the highest turnover where nobody reports one
     */
    public static Optional<Place> find(Act.Figure figure, List<Candle> candles) {
        if (candles.isEmpty()) return Optional.empty();
        Candle last = candles.get(candles.size() - 1);
        return switch (figure) {
            case LAST_PRICE -> Optional.of(Place.level(last, last.close().doubleValue()));
            case LAST_CANDLE -> Optional.of(Place.candle(last));
            case WIDEST_CANDLE -> largest(candles, candle -> high(candle) - low(candle)).map(Place::candle);
            case MOST_VOLUME -> largest(candles, candle -> candle.volume() == null ? 0 : candle.volume().doubleValue()).map(Place::candle);
            case SUPPORT -> candles.size() < FEWEST ? Optional.empty() : Optional.of(level(candles, true));
            case RESISTANCE -> candles.size() < FEWEST ? Optional.empty() : Optional.of(level(candles, false));
            case TREND_LINE -> candles.size() < FEWEST ? Optional.empty() : trend(candles);
        };
    }

    private static Optional<Candle> largest(List<Candle> candles, ToDoubleFunction<Candle> size) {
        return candles.stream().max(Comparator.comparingDouble(size)).filter(candle -> size.applyAsDouble(candle) > 0);
    }

    /** Where the price turned round most often, on the side of the present price the figure stands on. */
    private static Place level(List<Candle> candles, boolean below) {
        IntToDoubleFunction edge = edge(candles, below);
        double close = candles.get(candles.size() - 1).close().doubleValue(), same = tolerance(candles);
        List<Integer> turns = turns(candles, below);
        int best = -1, most = 0;
        double nearest = Double.MAX_VALUE;
        for (int turn : turns) {
            double price = edge.applyAsDouble(turn);
            if (below ? price > close : price < close) continue;
            int touches = 0;
            for (int other : turns) if (Math.abs(edge.applyAsDouble(other) - price) <= same) touches++;
            double away = Math.abs(close - price);
            if (touches > most || touches == most && away < nearest) {
                best = turn;
                most = touches;
                nearest = away;
            }
        }
        if (most >= 2) {
            double price = edge.applyAsDouble(best);
            List<Integer> touching = turns.stream().filter(turn -> Math.abs(edge.applyAsDouble(turn) - price) <= same).toList();
            double middle = touching.stream().mapToDouble(edge::applyAsDouble).average().orElse(price);
            return Place.level(candles.get(touching.get(0)), middle);
        }
        // Nothing held twice: the outermost price is the one everybody sees.
        int outermost = 0;
        for (int index = 1; index < candles.size(); index++) {
            if (below ? edge.applyAsDouble(index) < edge.applyAsDouble(outermost) : edge.applyAsDouble(index) > edge.applyAsDouble(outermost)) outermost = index;
        }
        return Place.level(candles.get(outermost), edge.applyAsDouble(outermost));
    }

    /**
     * Under the lows of a rise, or over the highs of a fall. A price that fell for months and has been rising since has
     * its line under the last rise, however the whole stretch looks. Only where the last days broke every line, it is the
     * one that held until then.
     */
    private static Optional<Place> trend(List<Candle> candles) {
        for (int seen = candles.size(); seen >= FEWEST; seen = seen * 3 / 4) {
            List<Candle> part = candles.subList(0, seen);
            boolean rising = slope(part) >= 0;
            Optional<Place> line = trend(part, rising).or(() -> trend(part, !rising));
            if (line.isPresent()) return line;
        }
        return Optional.empty();
    }

    private static Optional<Place> trend(List<Candle> candles, boolean rising) {
        IntToDoubleFunction edge = edge(candles, rising);
        double give = tolerance(candles);
        List<Integer> turns = new ArrayList<>(turns(candles, rising));
        // The outermost price of the first half is a start even where it is no turn, e.g. at the very beginning.
        int start = 0;
        for (int index = 1; index < candles.size() / 2; index++) {
            if (rising ? edge.applyAsDouble(index) < edge.applyAsDouble(start) : edge.applyAsDouble(index) > edge.applyAsDouble(start)) start = index;
        }
        if (!turns.contains(start)) turns.add(0, start);
        int from = -1, to = -1, most = 0;
        for (int first : turns) {
            for (int second : turns) {
                if (second - first < Math.max(2, candles.size() / 10)) continue;
                double a = edge.applyAsDouble(first), step = (edge.applyAsDouble(second) - a) / (second - first);
                if (rising ? step <= 0 : step >= 0) continue;
                boolean holds = true;
                int touches = 0;
                for (int index = first; index < candles.size() && holds; index++) {
                    double line = a + step * (index - first), off = rising ? edge.applyAsDouble(index) - line : line - edge.applyAsDouble(index);
                    if (off < -give) holds = false;
                    if (Math.abs(off) <= give && turns.contains(index)) touches++;
                }
                // Among lines that hold, the one with more touches, then the longer one.
                if (holds && (touches > most || touches == most && second - first > to - from)) {
                    from = first;
                    to = second;
                    most = touches;
                }
            }
        }
        if (from < 0) return Optional.empty();
        return Optional.of(new Place(Shape.LINE, new Spot(candles.get(from).time(), edge.applyAsDouble(from)),
                new Spot(candles.get(to).time(), edge.applyAsDouble(to))));
    }

    private static IntToDoubleFunction edge(List<Candle> candles, boolean low) {
        return index -> low ? low(candles.get(index)) : high(candles.get(index));
    }

    /** The candles whose low, or high, sticks out on both sides. */
    private static List<Integer> turns(List<Candle> candles, boolean low) {
        IntToDoubleFunction edge = edge(candles, low);
        int reach = Math.max(2, candles.size() / 40);
        List<Integer> turns = new ArrayList<>();
        for (int index = reach; index < candles.size() - reach; index++) {
            boolean turn = true;
            for (int near = index - reach; near <= index + reach && turn; near++) {
                if (near == index) continue;
                double by = low ? edge.applyAsDouble(near) - edge.applyAsDouble(index) : edge.applyAsDouble(index) - edge.applyAsDouble(near);
                // Of equal neighbours the first one is the turn.
                if (by < 0 || by == 0 && near < index) turn = false;
            }
            if (turn) turns.add(index);
        }
        return turns;
    }

    /** Prices this close to each other count as the same one: half the height of an ordinary candle. */
    private static double tolerance(List<Candle> candles) {
        double height = candles.stream().mapToDouble(candle -> high(candle) - low(candle)).average().orElse(0);
        return Math.max(height / 2, candles.get(candles.size() - 1).close().abs().max(BigDecimal.ZERO).doubleValue() * 0.0005);
    }

    private static double slope(List<Candle> candles) {
        double middle = (candles.size() - 1) / 2.0, sum = 0;
        for (int index = 0; index < candles.size(); index++) sum += (index - middle) * candles.get(index).close().doubleValue();
        return sum;
    }

    private static double high(Candle candle) {
        return candle.high().doubleValue();
    }

    private static double low(Candle candle) {
        return candle.low().doubleValue();
    }
}
