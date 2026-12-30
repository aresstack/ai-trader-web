package com.aresstack.aitrader.analysis.pattern;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static com.aresstack.aitrader.analysis.pattern.PatternKind.*;

/**
 * The 44 candlestick patterns of issue 32 as rules of our own. Every rule looks at the pattern's
 * candles and at the candles before them (average size, trend), never at later ones, so a
 * pattern is known at the close of its last candle.
 *
 * <p>Definitions follow the common literature (Nison; Bulkowski); where sources differ, the
 * choice is written down in docs/domain/mustererkennung.md. A candle without any range
 * (open = high = low = close, e.g. a minute without a trade) carries no information and is part
 * of no pattern.
 */
public final class CandlePatterns implements PatternDetector {

    /** One rule: the pattern ends at candle {@code i} of the context. */
    private interface Rule {
        boolean matches(Context c, int i);
    }

    /** Where a shape has to stand to say something. */
    private enum Place {
        /** Anywhere: the shape itself is the statement. */
        ANY,
        /** At the low of the candles before, as it ends a fall. */
        LOW,
        /** At the high of the candles before, as it ends a rise. */
        HIGH,
        /** A shape that occurs every few candles: at the high after a rise or at the low after a fall. */
        QUIET,
        /** A frequent strong candle: it takes the price to a new high. */
        NEW_HIGH,
        /** A frequent strong candle: it takes the price to a new low. */
        NEW_LOW
    }

    private record Entry(PatternKind kind, int bars, Place place, Rule rule) {
    }

    private static final List<Entry> RULES = List.of(
            new Entry(DOJI, 1, Place.QUIET, (c, i) -> c.doji(i) && !c.dragonfly(i) && !c.gravestone(i)),
            new Entry(DRAGONFLY_DOJI, 1, Place.QUIET, Context::dragonfly),
            new Entry(GRAVESTONE_DOJI, 1, Place.QUIET, Context::gravestone),
            new Entry(LONG_LOWER_SHADOW, 1, Place.QUIET, (c, i) -> c.s.lowerShadow(i) >= c.set.longShadowShare() * c.s.range(i)),
            new Entry(LONG_UPPER_SHADOW, 1, Place.QUIET, (c, i) -> c.s.upperShadow(i) >= c.set.longShadowShare() * c.s.range(i)),
            new Entry(MARUBOZU_WHITE, 1, Place.NEW_HIGH, (c, i) -> c.s.white(i) && c.marubozu(i)),
            new Entry(MARUBOZU_BLACK, 1, Place.NEW_LOW, (c, i) -> c.s.black(i) && c.marubozu(i)),
            new Entry(SPINNING_TOP_WHITE, 1, Place.QUIET, (c, i) -> c.s.white(i) && c.spinningTop(i)),
            new Entry(SPINNING_TOP_BLACK, 1, Place.QUIET, (c, i) -> c.s.black(i) && c.spinningTop(i)),
            new Entry(HAMMER, 1, Place.LOW, (c, i) -> c.hammerShape(i) && c.trend(i) < 0),
            new Entry(HANGING_MAN, 1, Place.HIGH, (c, i) -> c.hammerShape(i) && c.trend(i) > 0),
            new Entry(INVERTED_HAMMER, 1, Place.LOW, (c, i) -> c.starShape(i) && c.trend(i) < 0),
            new Entry(SHOOTING_STAR, 1, Place.HIGH, (c, i) -> c.starShape(i) && c.trend(i) > 0),
            new Entry(RISING_WINDOW, 2, Place.ANY, (c, i) -> c.gapUp(i)),
            new Entry(FALLING_WINDOW, 2, Place.ANY, (c, i) -> c.gapDown(i)),
            new Entry(ENGULFING_BULLISH, 2, Place.LOW, (c, i) -> c.trend(i - 1) < 0 && c.s.black(i - 1) && c.s.white(i)
                    && c.s.open(i) <= c.s.close(i - 1) && c.s.close(i) >= c.s.open(i - 1) && c.engulfs(i)),
            new Entry(ENGULFING_BEARISH, 2, Place.HIGH, (c, i) -> c.trend(i - 1) > 0 && c.s.white(i - 1) && c.s.black(i)
                    && c.s.open(i) >= c.s.close(i - 1) && c.s.close(i) <= c.s.open(i - 1) && c.engulfs(i)),
            new Entry(HARAMI_BULLISH, 2, Place.LOW, (c, i) -> c.trend(i - 1) < 0 && c.s.black(i - 1) && c.longBody(i - 1)
                    && c.s.white(i) && !c.doji(i) && c.inside(i)),
            new Entry(HARAMI_BEARISH, 2, Place.HIGH, (c, i) -> c.trend(i - 1) > 0 && c.s.white(i - 1) && c.longBody(i - 1)
                    && c.s.black(i) && !c.doji(i) && c.inside(i)),
            new Entry(HARAMI_CROSS_BULLISH, 2, Place.LOW, (c, i) -> c.trend(i - 1) < 0 && c.s.black(i - 1) && c.longBody(i - 1)
                    && c.doji(i) && c.inside(i)),
            new Entry(HARAMI_CROSS_BEARISH, 2, Place.HIGH, (c, i) -> c.trend(i - 1) > 0 && c.s.white(i - 1) && c.longBody(i - 1)
                    && c.doji(i) && c.inside(i)),
            new Entry(PIERCING, 2, Place.LOW, (c, i) -> c.trend(i - 1) < 0 && c.s.black(i - 1) && c.longBody(i - 1) && c.s.white(i)
                    && c.s.open(i) <= c.s.close(i - 1) && c.s.close(i) > c.middle(i - 1) && c.s.close(i) < c.s.open(i - 1)),
            new Entry(DARK_CLOUD_COVER, 2, Place.HIGH, (c, i) -> c.trend(i - 1) > 0 && c.s.white(i - 1) && c.longBody(i - 1) && c.s.black(i)
                    && c.s.open(i) >= c.s.close(i - 1) && c.s.close(i) < c.middle(i - 1) && c.s.close(i) > c.s.open(i - 1)),
            new Entry(ON_NECK, 2, Place.ANY, (c, i) -> c.trend(i - 1) < 0 && c.s.black(i - 1) && c.longBody(i - 1) && c.s.white(i)
                    && c.s.open(i) < c.s.close(i - 1) && c.equal(c.s.close(i), c.s.low(i - 1), i - 1)),
            new Entry(DOJI_STAR_BULLISH, 2, Place.LOW, (c, i) -> c.trend(i - 1) < 0 && c.s.black(i - 1) && c.longBody(i - 1)
                    && c.doji(i) && c.s.bodyHigh(i) < c.s.close(i - 1)),
            new Entry(DOJI_STAR_BEARISH, 2, Place.HIGH, (c, i) -> c.trend(i - 1) > 0 && c.s.white(i - 1) && c.longBody(i - 1)
                    && c.doji(i) && c.s.bodyLow(i) > c.s.close(i - 1)),
            new Entry(TWEEZER_BOTTOM, 2, Place.LOW, (c, i) -> c.trend(i - 1) < 0 && c.s.black(i - 1) && c.s.white(i)
                    && c.equal(c.s.low(i), c.s.low(i - 1), i - 1)),
            new Entry(TWEEZER_TOP, 2, Place.HIGH, (c, i) -> c.trend(i - 1) > 0 && c.s.white(i - 1) && c.s.black(i)
                    && c.equal(c.s.high(i), c.s.high(i - 1), i - 1)),
            new Entry(KICKING_BULLISH, 2, Place.ANY, (c, i) -> c.s.black(i - 1) && c.marubozu(i - 1) && c.s.white(i) && c.marubozu(i)
                    && c.s.low(i) > c.s.high(i - 1)),
            new Entry(KICKING_BEARISH, 2, Place.ANY, (c, i) -> c.s.white(i - 1) && c.marubozu(i - 1) && c.s.black(i) && c.marubozu(i)
                    && c.s.high(i) < c.s.low(i - 1)),
            new Entry(MORNING_STAR, 3, Place.LOW, (c, i) -> c.morning(i) && !c.doji(i - 1)),
            new Entry(MORNING_DOJI_STAR, 3, Place.LOW, (c, i) -> c.morning(i) && c.doji(i - 1)),
            new Entry(EVENING_STAR, 3, Place.HIGH, (c, i) -> c.evening(i) && !c.doji(i - 1)),
            new Entry(EVENING_DOJI_STAR, 3, Place.HIGH, (c, i) -> c.evening(i) && c.doji(i - 1)),
            new Entry(ABANDONED_BABY_BULLISH, 3, Place.LOW, (c, i) -> c.trend(i - 2) < 0 && c.s.black(i - 2) && c.doji(i - 1)
                    && c.s.high(i - 1) < c.s.low(i - 2) && c.s.white(i) && c.s.low(i) > c.s.high(i - 1)),
            new Entry(ABANDONED_BABY_BEARISH, 3, Place.HIGH, (c, i) -> c.trend(i - 2) > 0 && c.s.white(i - 2) && c.doji(i - 1)
                    && c.s.low(i - 1) > c.s.high(i - 2) && c.s.black(i) && c.s.high(i) < c.s.low(i - 1)),
            // In a long run every further candle would complete the pattern again: only the first three count.
            new Entry(THREE_WHITE_SOLDIERS, 3, Place.ANY, (c, i) -> c.soldiers(i) && !(c.usable(i - 3, i - 1) && c.soldiers(i - 1))),
            new Entry(THREE_BLACK_CROWS, 3, Place.ANY, (c, i) -> c.crows(i) && !(c.usable(i - 3, i - 1) && c.crows(i - 1))),
            new Entry(TRI_STAR_BULLISH, 3, Place.LOW, (c, i) -> c.trend(i - 2) < 0 && c.doji(i - 2) && c.doji(i - 1) && c.doji(i)
                    && c.s.bodyHigh(i - 1) < c.s.bodyLow(i - 2) && c.s.bodyHigh(i - 1) < c.s.bodyLow(i)),
            new Entry(TRI_STAR_BEARISH, 3, Place.HIGH, (c, i) -> c.trend(i - 2) > 0 && c.doji(i - 2) && c.doji(i - 1) && c.doji(i)
                    && c.s.bodyLow(i - 1) > c.s.bodyHigh(i - 2) && c.s.bodyLow(i - 1) > c.s.bodyHigh(i)),
            new Entry(UPSIDE_TASUKI_GAP, 3, Place.ANY, (c, i) -> c.s.white(i - 2) && c.s.white(i - 1) && c.gapUp(i - 1)
                    && c.s.black(i) && c.s.open(i) < c.s.close(i - 1) && c.s.open(i) > c.s.open(i - 1)
                    && c.s.close(i) < c.s.open(i - 1) && c.s.close(i) > c.s.high(i - 2)),
            new Entry(DOWNSIDE_TASUKI_GAP, 3, Place.ANY, (c, i) -> c.s.black(i - 2) && c.s.black(i - 1) && c.gapDown(i - 1)
                    && c.s.white(i) && c.s.open(i) > c.s.close(i - 1) && c.s.open(i) < c.s.open(i - 1)
                    && c.s.close(i) > c.s.open(i - 1) && c.s.close(i) < c.s.low(i - 2)),
            new Entry(RISING_THREE_METHODS, 5, Place.ANY, (c, i) -> c.threeMethods(i, true)),
            new Entry(FALLING_THREE_METHODS, 5, Place.ANY, (c, i) -> c.threeMethods(i, false)));

    private static final Set<PatternKind> KINDS = EnumSet.noneOf(PatternKind.class);

    static {
        for (Entry entry : RULES) KINDS.add(entry.kind());
    }

    @Override public Set<PatternKind> kinds() {
        return KINDS;
    }

    /** Candles needed before the first one of a pattern: the average and the trend look this far back. */
    public static int warmUp(PatternSettings settings) {
        return Math.max(settings.averagePeriod(), settings.trendPeriod() + 1);
    }

    /** Number of candles the pattern consists of. */
    public static int bars(PatternKind kind) {
        for (Entry entry : RULES) {
            if (entry.kind() == kind) return entry.bars();
        }
        throw new IllegalArgumentException("No candlestick pattern: " + kind);
    }

    @Override public List<PatternMatch> detect(PatternSeries series, Set<PatternKind> wanted, PatternSettings settings) {
        List<PatternMatch> matches = new ArrayList<>();
        Context context = new Context(series, settings);
        int warmUp = warmUp(settings);
        for (Entry entry : RULES) {
            if (!wanted.contains(entry.kind())) continue;
            for (int i = warmUp + entry.bars() - 1; i < series.size(); i++) {
                int first = i - entry.bars() + 1;
                if (!context.usable(first, i)) continue;
                if (entry.rule().matches(context, i) && context.says(entry.place(), first, i)) {
                    matches.add(PatternMatch.candles(entry.kind(), first, i));
                }
            }
        }
        return matches;
    }

    /** The shared vocabulary of the rules: what long, short, doji, equal and trend mean. */
    private static final class Context {
        final PatternSeries s;
        final PatternSettings set;

        Context(PatternSeries series, PatternSettings settings) {
            this.s = series;
            this.set = settings;
        }

        /** All candles valid and with a range, and the averages before the first one exist. */
        boolean usable(int first, int last) {
            if (!s.valid(first - Math.max(set.averagePeriod(), set.trendPeriod() + 1), last)) return false;
            for (int i = first; i <= last; i++) {
                if (s.range(i) <= 0) return false;
            }
            return averageRange(first) > 0;
        }

        /**
         * True when the shape says something where it stands: large enough to be more than noise, in a
         * price that is really traded, and at the place in the move the pattern is about.
         */
        boolean says(Place place, int first, int last) {
            double high = s.high(first), low = s.low(first);
            for (int i = first + 1; i <= last; i++) {
                high = Math.max(high, s.high(i));
                low = Math.min(low, s.low(i));
            }
            if (high - low < set.leastRange() * averageRange(first)) return false;
            if (!traded(first) || !formed(first, last, high - low)) return false;
            return switch (place) {
                case ANY -> true;
                case LOW -> atLow(first, low, set.edge());
                case HIGH -> atHigh(first, high, set.edge());
                case QUIET -> !set.quietShapesAtEdgeOnly()
                        || (trend(first) < 0 ? atLow(first, low, set.edge()) : trend(first) > 0 && atHigh(first, high, set.edge()));
                case NEW_HIGH -> !set.quietShapesAtEdgeOnly() || atHigh(first, high, 0);
                case NEW_LOW -> !set.quietShapesAtEdgeOnly() || atLow(first, low, 0);
            };
        }

        /** The price moved in most of the candles before: a security that hardly trades draws no patterns. */
        private boolean traded(int first) {
            if (set.tradedShare() <= 0) return true;
            int moved = 0;
            for (int i = first - set.averagePeriod(); i < first; i++) if (s.range(i) > 0) moved++;
            return moved >= set.tradedShare() * set.averagePeriod();
        }

        /**
         * The pattern reaches over enough price steps to have a form. The step is not known, but between so
         * many prices the smallest difference is one, or a few where the price is far from being so coarse.
         */
        private boolean formed(int first, int last, double range) {
            if (set.priceSteps() <= 0) return true;
            double step = Double.POSITIVE_INFINITY;
            double nothing = 1e-7 * s.high(last);
            for (int i = first - set.averagePeriod() + 1; i <= last; i++) {
                double[] apart = {s.body(i), s.upperShadow(i), s.lowerShadow(i), Math.abs(s.open(i) - s.close(i - 1)),
                        Math.abs(s.high(i) - s.high(i - 1)), Math.abs(s.low(i) - s.low(i - 1))};
                for (double difference : apart) if (difference > nothing) step = Math.min(step, difference);
            }
            return range > (set.priceSteps() - 0.5) * step;
        }

        /** The low is that of the move: no candle of the trend before went lower by more than the tolerance. */
        private boolean atLow(int first, double low, double edge) {
            double lowest = Double.POSITIVE_INFINITY;
            for (int i = first - set.trendPeriod(); i < first; i++) lowest = Math.min(lowest, s.low(i));
            return low <= lowest + edge * averageRange(first);
        }

        private boolean atHigh(int first, double high, double edge) {
            double highest = Double.NEGATIVE_INFINITY;
            for (int i = first - set.trendPeriod(); i < first; i++) highest = Math.max(highest, s.high(i));
            return high >= highest - edge * averageRange(first);
        }

        /** Candle i and the one before have no price in common, by more than a hair. */
        boolean gapUp(int i) {
            double gap = s.low(i) - s.high(i - 1);
            return gap > 0 && gap >= set.leastGap() * averageRange(i - 1);
        }

        boolean gapDown(int i) {
            double gap = s.low(i - 1) - s.high(i);
            return gap > 0 && gap >= set.leastGap() * averageRange(i - 1);
        }

        /** The larger of two bodies, and large enough to be a turn. */
        boolean engulfs(int i) {
            return s.body(i) > s.body(i - 1) && s.body(i) >= set.engulfingBody() * averageBody(i - 1);
        }

        double averageRange(int i) {
            return s.averageRange(i, set.averagePeriod());
        }

        double averageBody(int i) {
            return s.averageBody(i, set.averagePeriod());
        }

        boolean longBody(int i) {
            return s.body(i) > set.longBody() * averageBody(i) && !doji(i);
        }

        boolean shortBody(int i) {
            return s.body(i) <= set.shortBody() * averageBody(i) || doji(i);
        }

        boolean doji(int i) {
            return s.body(i) <= set.dojiBody() * averageRange(i);
        }

        boolean dragonfly(int i) {
            return doji(i) && s.upperShadow(i) <= set.shortShadow() * s.range(i) && s.lowerShadow(i) >= 0.6 * s.range(i);
        }

        boolean gravestone(int i) {
            return doji(i) && s.lowerShadow(i) <= set.shortShadow() * s.range(i) && s.upperShadow(i) >= 0.6 * s.range(i);
        }

        /** Long body with next to no shadows: at most half the usual short-shadow share on each side. */
        boolean marubozu(int i) {
            double limit = set.shortShadow() / 2 * s.range(i);
            return longBody(i) && s.upperShadow(i) <= limit && s.lowerShadow(i) <= limit;
        }

        boolean spinningTop(int i) {
            return !doji(i) && s.body(i) <= set.shortBody() * averageBody(i)
                    && s.upperShadow(i) > s.body(i) && s.lowerShadow(i) > s.body(i);
        }

        /** Small body at the top, lower shadow at least twice the body, next to no upper shadow. */
        boolean hammerShape(int i) {
            return !doji(i) && s.body(i) <= s.range(i) / 3 && s.lowerShadow(i) >= 2 * s.body(i)
                    && s.upperShadow(i) <= set.shortShadow() * s.range(i);
        }

        /** The hammer upside down: small body at the bottom, long upper shadow. */
        boolean starShape(int i) {
            return !doji(i) && s.body(i) <= s.range(i) / 3 && s.upperShadow(i) >= 2 * s.body(i)
                    && s.lowerShadow(i) <= set.shortShadow() * s.range(i);
        }

        /** Body of candle i inside the body of the candle before. */
        boolean inside(int i) {
            return s.bodyHigh(i) <= s.bodyHigh(i - 1) && s.bodyLow(i) >= s.bodyLow(i - 1) && s.body(i) < s.body(i - 1);
        }

        double middle(int i) {
            return (s.open(i) + s.close(i)) / 2;
        }

        boolean equal(double a, double b, int i) {
            return Math.abs(a - b) <= set.equalRange() * averageRange(i);
        }

        /**
         * The trend the pattern starting at {@code first} meets: +1 when the close before it lies
         * clearly above the close {@code trendPeriod} candles earlier, -1 when clearly below, else 0.
         */
        int trend(int first) {
            int last = first - 1;
            int from = last - set.trendPeriod();
            if (from < 0) return 0;
            double move = s.close(last) - s.close(from);
            double unit = set.trendMove() * averageRange(first);
            return move > unit ? 1 : move < -unit ? -1 : 0;
        }

        /** Long black, a small body at or below its close, then a white candle closing above its middle. */
        boolean morning(int i) {
            return trend(i - 2) < 0 && s.black(i - 2) && longBody(i - 2) && shortBody(i - 1)
                    && s.bodyHigh(i - 1) <= s.close(i - 2) + set.equalRange() * averageRange(i - 2)
                    && s.white(i) && s.close(i) > middle(i - 2) && s.bodyLow(i - 1) < s.bodyLow(i);
        }

        boolean evening(int i) {
            return trend(i - 2) > 0 && s.white(i - 2) && longBody(i - 2) && shortBody(i - 1)
                    && s.bodyLow(i - 1) >= s.close(i - 2) - set.equalRange() * averageRange(i - 2)
                    && s.black(i) && s.close(i) < middle(i - 2) && s.bodyHigh(i - 1) > s.bodyHigh(i);
        }

        /** Three long white candles, each opening inside the body before and closing higher near its high. */
        boolean soldiers(int i) {
            for (int k = i - 2; k <= i; k++) {
                if (!s.white(k) || !longBody(k) || s.upperShadow(k) > 0.25 * s.range(k)) return false;
                if (k > i - 2 && (s.open(k) < s.open(k - 1) || s.open(k) > s.close(k - 1) || s.close(k) <= s.close(k - 1))) return false;
            }
            return true;
        }

        boolean crows(int i) {
            for (int k = i - 2; k <= i; k++) {
                if (!s.black(k) || !longBody(k) || s.lowerShadow(k) > 0.25 * s.range(k)) return false;
                if (k > i - 2 && (s.open(k) > s.open(k - 1) || s.open(k) < s.close(k - 1) || s.close(k) >= s.close(k - 1))) return false;
            }
            return true;
        }

        /**
         * A long candle, three small ones against it that stay inside its range, and a second long
         * candle in the first one's direction that closes beyond its close.
         */
        boolean threeMethods(int i, boolean rising) {
            int first = i - 4;
            if (!longBody(first) || !longBody(i) || (rising ? !s.white(first) || !s.white(i) : !s.black(first) || !s.black(i))) return false;
            for (int k = first + 1; k < i; k++) {
                if (s.body(k) >= s.body(first) * 0.6 || s.high(k) > s.high(first) || s.low(k) < s.low(first)) return false;
            }
            if (rising) return s.close(i - 1) < s.close(first + 1) && s.open(i) > s.close(i - 1) && s.close(i) > s.close(first);
            return s.close(i - 1) > s.close(first + 1) && s.open(i) < s.close(i - 1) && s.close(i) < s.close(first);
        }
    }
}
