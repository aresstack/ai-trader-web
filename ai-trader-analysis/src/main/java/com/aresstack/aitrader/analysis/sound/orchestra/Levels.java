package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.sound.LongTermCharacter;

import java.util.ArrayList;
import java.util.List;

/**
 * The time levels of an instrument from long to short, each with the direction of its course, and whether
 * the indicators of a level speak against it. The long levels are the world the price moves in; they are
 * not voices of their own and are heard only at the seams of the piece.
 *
 * @param levels        from the longest to the shortest; a level the prices do not reach is left out
 * @param contradiction the longest level whose indicators point against its course; null when none does
 */
public record Levels(List<Level> levels, Contradiction contradiction) {
    /** The levels, with the trading days each one reads and how its closes are thinned out for its indicators. */
    public enum Span {
        YEARS("Jahre", 2000, 21), MONTHS("Monate", 126, 5), WEEKS("Wochen", 30, 1), NOW("jetzt", 0, 1);

        private final String text;
        private final int days;
        private final int every;

        Span(String text, int days, int every) {
            this.text = text;
            this.days = days;
            this.every = every;
        }

        public String text() {
            return text;
        }
    }

    public record Level(Span span, Direction direction) {
    }

    /** @param witness where the indicators of that level point */
    public record Contradiction(Span span, Direction witness) {
    }

    public Levels {
        levels = List.copyOf(levels);
    }

    /** Nothing known. */
    public static final Levels NONE = new Levels(List.of(), null);

    /** A course counts as directed when its net move is larger than its own fluctuation would usually make it. */
    static final double DIRECTED = 1.0;
    /** A level of years needs at least this many trading days. */
    static final int YEARS_FEWEST = 500;

    /**
     * @param daily daily closes of closed days, oldest first; may be empty
     * @param now   the direction of the running trend in the chart, the shortest level
     * @param chart the closes of the chart's closed candles, for the indicators of that level
     */
    public static Levels of(double[] daily, Direction now, double[] chart) {
        List<Level> levels = new ArrayList<>();
        Contradiction contradiction = null;
        for (Span span : Span.values()) {
            double[] closes;
            Direction direction;
            if (span == Span.NOW) {
                closes = chart;
                direction = now;
            } else {
                if (daily.length < (span == Span.YEARS ? YEARS_FEWEST : span.days)) continue;
                int from = Math.max(0, daily.length - span.days);
                double[] logs = new double[daily.length - from];
                for (int i = from; i < daily.length; i++) logs[i - from] = Math.log(daily[i]);
                direction = Direction.of(LongTermCharacter.direction(logs, 0), DIRECTED);
                // The indicators of a level read candles of its own size: months for the years, weeks for the months.
                closes = Series.thinned(daily, span.every);
            }
            levels.add(new Level(span, direction));
            if (contradiction != null) continue;
            Direction trend = Series.trend(closes), momentum = Series.momentum(closes);
            if (trend.against(direction)) contradiction = new Contradiction(span, trend);
            else if (momentum.against(direction)) contradiction = new Contradiction(span, momentum);
        }
        return new Levels(levels, contradiction);
    }

    /** The direction of the longest level; NONE when there is no level. */
    public Direction longest() {
        return levels.isEmpty() ? Direction.NONE : levels.getFirst().direction();
    }

    /** One letter per level, for telling whether the situation is the same as before. */
    public String signature() {
        StringBuilder text = new StringBuilder();
        for (Level level : levels) text.append(level.span().name().charAt(0)).append(level.direction().sign() + 1);
        if (contradiction != null) text.append('!').append(contradiction.span().name().charAt(0));
        return text.toString();
    }
}
