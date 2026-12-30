package com.aresstack.aitrader.analysis.pattern;

import com.aresstack.aitrader.analysis.pattern.PatternMatch.Line;
import com.aresstack.aitrader.analysis.pattern.PatternMatch.LineRole;
import com.aresstack.aitrader.analysis.pattern.PatternMatch.Point;
import com.aresstack.aitrader.analysis.pattern.PatternMatch.Status;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static com.aresstack.aitrader.analysis.pattern.PatternKind.*;

/**
 * The 17 chart formations of issue 32, found on swing points.
 *
 * <p>How it works: swing highs and lows (a candle whose high/low is beyond {@code swingStrength}
 * neighbours on each side) are put into an alternating high-low sequence, at two scales (the
 * configured strength and twice that). Whenever the close of a candle confirms a new swing, the
 * rules look at the last swings; so a formation is known at that close and built only from
 * candles up to it. After that the formation is followed: a close beyond its trigger line
 * confirms it, a close beyond the opposite level makes it fail, and after the follow-up window it
 * expires. Heights are measured in average candle ranges, levels are compared relative to the
 * formation's height.
 *
 * <p>Top and bottom variants share one rule: the bottom variant is the top variant on mirrored
 * prices. Of formations of the same kind that share a third or more of the shorter one, the first
 * one known stays.
 *
 * <p>Four swings at the right heights are not yet a formation. What only looks like one to the rules
 * and to nobody else is left out by a few further conditions: a reversal needs a move that it can turn,
 * borders hold the closes between them, no swing is a mere twitch after a large one, and the whole is
 * wide enough and close enough to its textbook shape ({@link PatternQuality}).
 */
public final class ChartFormations implements PatternDetector {
    private static final Set<PatternKind> KINDS = EnumSet.of(BEARISH_FLAG, BULLISH_FLAG, CUP_AND_HANDLE, INVERTED_CUP_AND_HANDLE,
            DOUBLE_BOTTOM, DOUBLE_TOP, ELLIOTT_WAVE, HEAD_AND_SHOULDERS, INVERTED_HEAD_AND_SHOULDERS, BEARISH_PENNANT,
            BULLISH_PENNANT, RECTANGLE, TRIANGLE, TRIPLE_BOTTOM, TRIPLE_TOP, FALLING_WEDGE, RISING_WEDGE);

    /** At least so many candles before a reversal formation are searched for the move it ends. */
    private static final int LEAD_BARS = 20;

    /** Outcome of one followed candle. */
    private enum Outcome { NONE, CONFIRM, CONFIRM_UP, CONFIRM_DOWN, FAIL }

    private interface Follow {
        Outcome at(int index, double close);
    }

    private record Candidate(PatternMatch match, Follow follow, int scale) {
    }

    @Override public Set<PatternKind> kinds() {
        return KINDS;
    }

    @Override public List<PatternMatch> detect(PatternSeries series, Set<PatternKind> wanted, PatternSettings settings) {
        List<Candidate> candidates = new ArrayList<>();
        int strength = Math.max(1, settings.swingStrength());
        new Scan(series, wanted, settings, strength, 0, candidates).run();
        new Scan(series, wanted, settings, strength * 2, 1, candidates).run();
        candidates.sort(Comparator.comparingInt((Candidate c) -> c.match().knownIndex()).thenComparingInt(Candidate::scale)
                .thenComparingInt(c -> c.match().startIndex()));
        List<PatternMatch> kept = new ArrayList<>();
        for (Candidate candidate : candidates) {
            PatternMatch match = candidate.match();
            if (overlapsEarlier(kept, match)) continue;
            supersede(kept, match);
            kept.add(follow(series, candidate, settings));
        }
        return kept;
    }

    private static boolean overlapsEarlier(List<PatternMatch> kept, PatternMatch match) {
        for (PatternMatch other : kept) {
            if (!sameFamily(other.kind(), match.kind()) || grownFrom(match.kind()) == other.kind()) continue;
            if (overlap(other, match)) return true;
        }
        return false;
    }

    /** A third or more of the shorter formation is shared. */
    private static boolean overlap(PatternMatch a, PatternMatch b) {
        int shared = Math.min(a.endIndex(), b.endIndex()) - Math.max(a.startIndex(), b.startIndex()) + 1;
        int shorter = Math.min(a.endIndex() - a.startIndex(), b.endIndex() - b.startIndex()) + 1;
        return shared * 3 >= shorter;
    }

    /**
     * A double top that gets a third top is a triple top from the close that shows it: the double
     * top, if still open then, ends there. What was known earlier stays as it was.
     */
    private static void supersede(List<PatternMatch> kept, PatternMatch match) {
        PatternKind smaller = grownFrom(match.kind());
        if (smaller == null) return;
        for (int k = 0; k < kept.size(); k++) {
            PatternMatch other = kept.get(k);
            if (other.kind() != smaller || !overlap(other, match)) continue;
            if (other.resolvedIndex() < 0 || other.resolvedIndex() > match.knownIndex()) {
                kept.set(k, new PatternMatch(other.kind(), other.kind().direction(), other.startIndex(), other.endIndex(),
                        other.knownIndex(), Status.EXPIRED, match.knownIndex(), other.points(), other.lines(), other.note()));
            }
        }
    }

    private static PatternKind grownFrom(PatternKind kind) {
        return kind == TRIPLE_TOP ? DOUBLE_TOP : kind == TRIPLE_BOTTOM ? DOUBLE_BOTTOM : null;
    }

    /** Kinds that describe the same stretch of prices, so only the first one known is kept. */
    private static boolean sameFamily(PatternKind a, PatternKind b) {
        return a == b || family(a) == family(b) && family(a) >= 0;
    }

    private static int family(PatternKind kind) {
        return switch (kind) {
            case DOUBLE_TOP, TRIPLE_TOP -> 1;
            case DOUBLE_BOTTOM, TRIPLE_BOTTOM -> 2;
            case TRIANGLE, RISING_WEDGE, FALLING_WEDGE, BULLISH_PENNANT, BEARISH_PENNANT -> 3;
            default -> -1;
        };
    }

    private static PatternMatch follow(PatternSeries series, Candidate candidate, PatternSettings settings) {
        PatternMatch match = candidate.match();
        int known = match.knownIndex();
        int window = Math.max(settings.followBars(), match.endIndex() - match.startIndex());
        for (int i = match.endIndex() + 1; i < series.size() && i <= known + window; i++) {
            if (!series.valid(i)) continue;
            Outcome outcome = candidate.follow().at(i, series.close(i));
            int at = Math.max(i, known);
            switch (outcome) {
                case CONFIRM: return match.resolved(Status.CONFIRMED, at);
                case CONFIRM_UP: return match.as(PatternDirection.BULLISH).resolved(Status.CONFIRMED, at);
                case CONFIRM_DOWN: return match.as(PatternDirection.BEARISH).resolved(Status.CONFIRMED, at);
                case FAIL: return match.resolved(Status.FAILED, at);
                default: break;
            }
        }
        if (known + window + 1 < series.size()) return match.resolved(Status.EXPIRED, known + window + 1);
        return match;
    }

    /** One pass over the swings of one scale. */
    private static final class Scan {
        private final PatternSeries s;
        private final Set<PatternKind> wanted;
        private final PatternSettings set;
        private final int strength;
        private final int scale;
        private final List<Candidate> out;
        private final List<SwingPoints.Swing> pivots = new ArrayList<>();

        Scan(PatternSeries series, Set<PatternKind> wanted, PatternSettings settings, int strength, int scale, List<Candidate> out) {
            this.s = series;
            this.wanted = wanted;
            this.set = settings;
            this.strength = strength;
            this.scale = scale;
            this.out = out;
        }

        void run() {
            List<SwingPoints.Swing> events = Pivots.events(s, strength);
            for (SwingPoints.Swing event : events) {
                if (!Pivots.accept(pivots, event)) continue;
                double unit = unit(event.confirmedIndex());
                if (Double.isNaN(unit) || unit <= 0) continue;
                examine(event.confirmedIndex(), unit);
            }
        }

        /** Mean candle range of the last {@code atrPeriod} candles up to and including {@code index}. */
        private double unit(int index) {
            return index + 1 > s.size() ? Double.NaN : averageRangeThrough(index);
        }

        private double averageRangeThrough(int index) {
            int from = index - set.atrPeriod() + 1;
            if (from < 0) return Double.NaN;
            double sum = 0;
            int count = 0;
            for (int i = from; i <= index; i++) {
                if (!s.valid(i)) continue;
                sum += s.range(i);
                count++;
            }
            return count * 2 < set.atrPeriod() ? Double.NaN : sum / count;
        }

        /** The k-th pivot counted from the newest (0 = newest). */
        private SwingPoints.Swing p(int k) {
            return pivots.get(pivots.size() - 1 - k);
        }

        private void examine(int known, double unit) {
            int n = pivots.size();
            for (int sign = 1; sign >= -1; sign -= 2) {
                boolean lastIsTop = p(0).high() == (sign > 0);
                boolean triple = false;
                if (lastIsTop && n >= 6) {
                    triple = tripleTop(sign, known, unit);
                    headAndShoulders(sign, known, unit);
                    elliott(sign, known, unit);
                }
                if (lastIsTop && n >= 4 && !triple) doubleTop(sign, known, unit);
                if (!lastIsTop && n >= 2) cup(sign, known, unit);
            }
            boolean flag = false;
            if (n >= 5) flag = flag(p(0).high() ? -1 : 1, known, unit);
            if (n >= 4 && !flag) {
                rectangle(known, unit);
                converging(known, unit, 4);
                if (n >= 5 && set.touches() > 4) converging(known, unit, 5);
            }
        }

        private boolean wants(PatternKind kind) {
            return wanted.contains(kind);
        }

        /** Wider than what is looked for, or so narrow that it is only a twitch. */
        private boolean unfit(int from, int to) {
            return to - from > set.maxFormationBars() || to - from + 1 < set.minFormationBars();
        }

        private boolean tooWide(int from, int to) {
            return to - from > set.maxFormationBars();
        }

        /**
         * A reversal ends a move: before the formation the price came from beyond its trigger line by the
         * wanted share of its height, and in that time it was not already higher than the formation itself.
         *
         * @param sign    +1 for a formation at a high, -1 for one at a low
         * @param start   first point of the formation
         * @param ceiling its highest level, mirrored for a low
         * @param neck    the level its break confirms, mirrored for a low
         */
        private boolean endsAMove(int sign, int start, int end, double ceiling, double neck, double height) {
            if (set.leadIn() <= 0) return true;
            double from = neck, highest = Double.NEGATIVE_INFINITY;
            for (int i = Math.max(0, start - Math.max(LEAD_BARS, end - start)); i < start; i++) {
                if (!s.valid(i)) continue;
                from = Math.min(from, sign > 0 ? s.low(i) : -s.high(i));
                highest = Math.max(highest, sign > 0 ? s.high(i) : -s.low(i));
            }
            return from <= neck - set.leadIn() * height && highest <= ceiling;
        }

        /** No close between the first and the last point lies clearly outside of the two borders. */
        private boolean holds(Line upper, Line lower, int start, int end, double height) {
            double tolerance = set.beyondBorder() * height;
            for (int i = start; i <= end; i++) {
                if (s.valid(i) && (s.close(i) > upper.at(i) + tolerance || s.close(i) < lower.at(i) - tolerance)) return false;
            }
            return true;
        }

        /** Each swing between the points reaches a fair share of the one before it. */
        private boolean even(List<Point> points) {
            for (int k = 2; k < points.size(); k++) {
                double before = Math.abs(points.get(k - 1).price() - points.get(k - 2).price());
                if (Math.abs(points.get(k).price() - points.get(k - 1).price()) < set.evenSwings() * before) return false;
            }
            return true;
        }

        private static Point point(SwingPoints.Swing swing, String label) {
            return new Point(swing.index(), swing.price(), label);
        }

        private static Line line(SwingPoints.Swing a, SwingPoints.Swing b, LineRole role) {
            return new Line(a.index(), a.price(), b.index(), b.price(), role);
        }

        private void add(PatternKind kind, PatternDirection direction, int start, int end, int known, List<Point> points,
                         List<Line> lines, String note, Follow follow) {
            PatternMatch match = new PatternMatch(kind, direction, start, end, known, Status.FORMING, -1, points, lines, note);
            if (PatternQuality.score(match).orElse(100) < set.leastQuality()) return;
            out.add(new Candidate(match, follow, scale));
        }

        // ── Double and triple tops/bottoms ─────────────────────

        private void doubleTop(int sign, int known, double unit) {
            PatternKind kind = sign > 0 ? DOUBLE_TOP : DOUBLE_BOTTOM;
            if (!wants(kind)) return;
            SwingPoints.Swing second = p(0), trough = p(1), first = p(2), before = p(3);
            if (unfit(first.index(), second.index())) return;
            double top1 = sign * first.price(), top2 = sign * second.price(), neck = sign * trough.price();
            double height = Math.min(top1, top2) - neck;
            if (height < set.minHeightAtr() * unit) return;
            double tolerance = set.levelTolerance() * height;
            if (Math.abs(top1 - top2) > tolerance || sign * before.price() >= neck) return;
            double ceiling = Math.max(top1, top2) + tolerance;
            if (!endsAMove(sign, first.index(), second.index(), ceiling, neck, height)) return;
            add(kind, kind.direction(), first.index(), second.index(), known,
                    List.of(point(first, "1"), point(trough, ""), point(second, "2")),
                    List.of(line(first, trough, LineRole.OUTLINE), line(trough, second, LineRole.OUTLINE),
                            new Line(trough.index(), trough.price(), known, trough.price(), LineRole.TRIGGER)),
                    "", (i, close) -> sign * close < neck ? Outcome.CONFIRM : sign * close > ceiling ? Outcome.FAIL : Outcome.NONE);
        }

        private boolean tripleTop(int sign, int known, double unit) {
            SwingPoints.Swing third = p(0), trough2 = p(1), second = p(2), trough1 = p(3), first = p(4), before = p(5);
            if (unfit(first.index(), third.index())) return false;
            double t1 = sign * first.price(), t2 = sign * second.price(), t3 = sign * third.price();
            double neck = Math.min(sign * trough1.price(), sign * trough2.price());
            double lowest = Math.min(t1, Math.min(t2, t3));
            double highest = Math.max(t1, Math.max(t2, t3));
            double height = lowest - neck;
            if (height < set.minHeightAtr() * unit) return false;
            double tolerance = set.levelTolerance() * height;
            if (highest - lowest > tolerance || sign * before.price() >= neck) return false;
            // Of three tops with one deep and one hardly visible trough the last two are one.
            if (lowest - Math.max(sign * trough1.price(), sign * trough2.price()) < set.evenSwings() * height) return false;
            if (!endsAMove(sign, first.index(), third.index(), highest + tolerance, neck, height)) return false;
            PatternKind kind = sign > 0 ? TRIPLE_TOP : TRIPLE_BOTTOM;
            // Only a triple top that is reported takes the place of the double top.
            if (!wants(kind)) return false;
            double ceiling = highest + tolerance;
            add(kind, kind.direction(), first.index(), third.index(), known,
                    List.of(point(first, "1"), point(trough1, ""), point(second, "2"), point(trough2, ""), point(third, "3")),
                    List.of(line(first, trough1, LineRole.OUTLINE), line(trough1, second, LineRole.OUTLINE),
                            line(second, trough2, LineRole.OUTLINE), line(trough2, third, LineRole.OUTLINE),
                            new Line(trough1.index(), sign * neck, known, sign * neck, LineRole.TRIGGER)),
                    "", (i, close) -> sign * close < neck ? Outcome.CONFIRM : sign * close > ceiling ? Outcome.FAIL : Outcome.NONE);
            return true;
        }

        // ── Head and shoulders ─────────────────────────────────

        private void headAndShoulders(int sign, int known, double unit) {
            PatternKind kind = sign > 0 ? HEAD_AND_SHOULDERS : INVERTED_HEAD_AND_SHOULDERS;
            if (!wants(kind)) return;
            SwingPoints.Swing right = p(0), trough2 = p(1), head = p(2), trough1 = p(3), left = p(4), before = p(5);
            if (unfit(left.index(), right.index())) return;
            double l = sign * left.price(), h = sign * head.price(), r = sign * right.price();
            double n1 = sign * trough1.price(), n2 = sign * trough2.price();
            double height = h - (n1 + n2) / 2;
            if (height < set.minHeightAtr() * unit) return;
            double tolerance = set.levelTolerance() * height;
            if (h < Math.max(l, r) + tolerance) return;
            if (Math.abs(l - r) > 2 * tolerance || Math.min(l, r) <= Math.max(n1, n2)) return;
            if (Math.abs(n1 - n2) > 0.5 * height || sign * before.price() >= Math.min(n1, n2)) return;
            if (!endsAMove(sign, left.index(), right.index(), h, Math.min(n1, n2), height)) return;
            Line neckline = line(trough1, trough2, LineRole.TRIGGER);
            double ceiling = r + tolerance;
            add(kind, kind.direction(), left.index(), right.index(), known,
                    List.of(point(left, "S"), point(trough1, ""), point(head, "K"), point(trough2, ""), point(right, "S")),
                    List.of(line(left, trough1, LineRole.OUTLINE), line(trough1, head, LineRole.OUTLINE),
                            line(head, trough2, LineRole.OUTLINE), line(trough2, right, LineRole.OUTLINE), neckline),
                    "", (i, close) -> sign * close < sign * neckline.at(i) ? Outcome.CONFIRM
                            : sign * close > ceiling ? Outcome.FAIL : Outcome.NONE);
        }

        // ── Elliott impulse ────────────────────────────────────

        /**
         * A five-wave impulse by the three hard rules only: wave 2 does not go beyond the start of
         * wave 1, wave 3 is not the shortest of 1, 3 and 5, and wave 4 does not enter wave 1. There
         * is no confirmation; a close beyond the end of wave 4 discards the count.
         */
        private void elliott(int sign, int known, double unit) {
            if (!wants(ELLIOTT_WAVE)) return;
            SwingPoints.Swing p5 = p(0), p4 = p(1), p3 = p(2), p2 = p(3), p1 = p(4), p0 = p(5);
            if (unfit(p0.index(), p5.index())) return;
            double v0 = sign * p0.price(), v1 = sign * p1.price(), v2 = sign * p2.price(), v3 = sign * p3.price(),
                    v4 = sign * p4.price(), v5 = sign * p5.price();
            double w1 = v1 - v0, w3 = v3 - v2, w5 = v5 - v4;
            if (v2 <= v0 || v3 <= v1 || v4 <= v1 || v5 <= v3) return;
            if (w3 < w1 && w3 < w5) return;
            if (v5 - v0 < 2 * set.minHeightAtr() * unit || w1 < unit) return;
            add(ELLIOTT_WAVE, sign > 0 ? PatternDirection.BULLISH : PatternDirection.BEARISH, p0.index(), p5.index(), known,
                    List.of(point(p0, "0"), point(p1, "1"), point(p2, "2"), point(p3, "3"), point(p4, "4"), point(p5, "5")),
                    List.of(line(p0, p1, LineRole.OUTLINE), line(p1, p2, LineRole.OUTLINE), line(p2, p3, LineRole.OUTLINE),
                            line(p3, p4, LineRole.OUTLINE), line(p4, p5, LineRole.OUTLINE)),
                    sign > 0 ? "Aufwärtsimpuls, Zählung nach drei Grundregeln" : "Abwärtsimpuls, Zählung nach drei Grundregeln",
                    (i, close) -> sign * close < v4 ? Outcome.FAIL : Outcome.NONE);
        }

        // ── Rectangle, triangle, wedges ────────────────────────

        private void rectangle(int known, double unit) {
            if (!wants(RECTANGLE)) return;
            SwingPoints.Swing[] highs = lastTwo(true);
            SwingPoints.Swing[] lows = lastTwo(false);
            int start = Math.min(highs[0].index(), lows[0].index());
            int end = Math.max(highs[1].index(), lows[1].index());
            if (unfit(start, end)) return;
            double upper = (highs[0].price() + highs[1].price()) / 2;
            double lower = (lows[0].price() + lows[1].price()) / 2;
            double height = upper - lower;
            if (height < set.minHeightAtr() * unit) return;
            double tolerance = set.levelTolerance() * height;
            if (Math.abs(highs[0].price() - highs[1].price()) > tolerance || Math.abs(lows[0].price() - lows[1].price()) > tolerance) return;
            double top = Math.max(highs[0].price(), highs[1].price());
            double bottom = Math.min(lows[0].price(), lows[1].price());
            Line above = new Line(start, upper, known, upper, LineRole.BOUNDARY), below = new Line(start, lower, known, lower, LineRole.BOUNDARY);
            List<Point> points = points(highs, lows);
            if (!holds(above, below, start, end, height) || !even(points)) return;
            add(RECTANGLE, PatternDirection.NEUTRAL, start, end, known, points, List.of(above, below),
                    "", (i, close) -> close > top ? Outcome.CONFIRM_UP : close < bottom ? Outcome.CONFIRM_DOWN : Outcome.NONE);
        }

        /**
         * Triangle and wedges: two borders that run towards each other, through the highs and the lows of the
         * last swings. A wedge has two of each. Four points are easily found in any rise and fall, so a triangle
         * has a fifth one on its borders unless the tolerances say otherwise.
         */
        private void converging(int known, double unit, int touches) {
            List<Point> points = new ArrayList<>();
            List<SwingPoints.Swing> highs = new ArrayList<>(), lows = new ArrayList<>();
            for (int k = touches - 1; k >= 0; k--) {
                (p(k).high() ? highs : lows).add(p(k));
                points.add(point(p(k), ""));
            }
            int start = points.get(0).index(), end = points.get(touches - 1).index();
            if (unfit(start, end) || end - start < 4) return;
            Line upper = line(highs.get(0), highs.get(highs.size() - 1), LineRole.BOUNDARY);
            Line lower = line(lows.get(0), lows.get(lows.size() - 1), LineRole.BOUNDARY);
            double gapStart = upper.at(start) - lower.at(start);
            double gapEnd = upper.at(end) - lower.at(end);
            if (gapStart < set.minHeightAtr() * unit || gapEnd <= 0 || gapEnd > set.convergence() * gapStart) return;
            // The borders must not have met by the time the formation is known.
            if (upper.at(known) - lower.at(known) <= 0) return;
            double up = upper.slope() * (end - start) / gapStart;
            double down = lower.slope() * (end - start) / gapStart;
            double flat = set.flatSlope();
            PatternKind kind;
            String note = "";
            if (up >= flat && down >= flat) kind = RISING_WEDGE;
            else if (up <= -flat && down <= -flat) kind = FALLING_WEDGE;
            else if (up <= -flat && down >= flat) { kind = TRIANGLE; note = "symmetrisch"; }
            else if (Math.abs(up) < flat && down >= flat) { kind = TRIANGLE; note = "aufsteigend"; }
            else if (up <= -flat && Math.abs(down) < flat) { kind = TRIANGLE; note = "absteigend"; }
            else return;
            if (!wants(kind) || touches != (kind == TRIANGLE ? set.touches() : 4)) return;
            if (!touch(highs, upper, gapStart) || !touch(lows, lower, gapStart)) return;
            if (!holds(upper, lower, start, end, gapStart) || !even(points)) return;
            // A falling wedge begins with its highest point, a rising one with its lowest. With one point more
            // before it, that is the way there and not a part of the wedge.
            boolean fromHigh = p(touches - 1).high();
            if (kind == FALLING_WEDGE && !fromHigh || kind == RISING_WEDGE && fromHigh) return;
            Follow follow = switch (kind) {
                case RISING_WEDGE -> (i, close) -> close < lower.at(i) ? Outcome.CONFIRM : close > upper.at(i) ? Outcome.FAIL : Outcome.NONE;
                case FALLING_WEDGE -> (i, close) -> close > upper.at(i) ? Outcome.CONFIRM : close < lower.at(i) ? Outcome.FAIL : Outcome.NONE;
                default -> (i, close) -> close > upper.at(i) ? Outcome.CONFIRM_UP : close < lower.at(i) ? Outcome.CONFIRM_DOWN : Outcome.NONE;
            };
            add(kind, kind.direction(), start, end, known, points, List.of(upper, lower), note, follow);
        }

        /** All of these swings lie on the border, within the tolerance for one level. */
        private boolean touch(List<SwingPoints.Swing> swings, Line border, double height) {
            for (SwingPoints.Swing swing : swings) {
                if (Math.abs(swing.price() - border.at(swing.index())) > set.levelTolerance() / 2 * height) return false;
            }
            return true;
        }

        /** The last two pivots of one type, older first. */
        private SwingPoints.Swing[] lastTwo(boolean high) {
            SwingPoints.Swing newer = p(0).high() == high ? p(0) : p(1);
            SwingPoints.Swing older = p(0).high() == high ? p(2) : p(3);
            return new SwingPoints.Swing[] {older, newer};
        }

        private static List<Point> points(SwingPoints.Swing[] highs, SwingPoints.Swing[] lows) {
            List<Point> points = new ArrayList<>(List.of(point(highs[0], ""), point(highs[1], ""), point(lows[0], ""), point(lows[1], "")));
            points.sort(Comparator.comparingInt(Point::index));
            return points;
        }

        // ── Flags and pennants ─────────────────────────────────

        /**
         * A steep move (the pole) and a short pause that gives back at most part of it: between
         * parallel borders a flag, between converging borders a pennant. {@code sign} +1 is the
         * bullish variant with the pole pointing up.
         */
        private boolean flag(int sign, int known, double unit) {
            SwingPoints.Swing p4 = p(0), p3 = p(1), p2 = p(2), p1 = p(3), p0 = p(4);
            double base = sign * p0.price(), tip = sign * p1.price(), a = sign * p2.price(), b = sign * p3.price(), c = sign * p4.price();
            double pole = tip - base;
            int poleBars = p1.index() - p0.index();
            if (pole < set.poleAtr() * unit || poleBars > set.poleMaxBars()) return false;
            if (p4.index() - p1.index() > Math.min(20, Math.max(10, 2 * poleBars))) return false;
            double floor = tip - set.flagRetrace() * pole;
            if (Math.min(a, c) < floor || b > tip + 0.1 * pole) return false;
            Line upper = line(p1, p3, LineRole.TRIGGER);
            Line lower = line(p2, p4, LineRole.BOUNDARY);
            double gapStart = sign * (upper.at(p1.index()) - lower.at(p1.index()));
            double gapEnd = sign * (upper.at(p4.index()) - lower.at(p4.index()));
            if (gapStart <= 0 || gapEnd <= 0) return false;
            boolean pennant = gapEnd <= 0.6 * gapStart && sign * upper.slope() < 0 && sign * lower.slope() > 0;
            boolean parallel = !pennant && gapEnd <= 1.5 * gapStart && gapEnd >= 0.6 * gapStart;
            if (!pennant && !parallel) return false;
            PatternKind kind = pennant ? (sign > 0 ? BULLISH_PENNANT : BEARISH_PENNANT) : (sign > 0 ? BULLISH_FLAG : BEARISH_FLAG);
            // A flag nobody asked for must not hide the rectangle or triangle that was asked for.
            if (!wants(kind)) return false;
            add(kind, kind.direction(), p0.index(), p4.index(), known,
                    List.of(point(p0, "Mast"), point(p1, ""), point(p2, ""), point(p3, ""), point(p4, "")),
                    List.of(line(p0, p1, LineRole.OUTLINE), upper, lower), "",
                    (i, close) -> sign * close > sign * upper.at(i) ? Outcome.CONFIRM : sign * close < floor ? Outcome.FAIL : Outcome.NONE);
            return true;
        }

        // ── Cup and handle ─────────────────────────────────────

        /**
         * A wide rounded trough between two rims at about the same level, then a shallow pullback
         * (the handle). Looked for when a swing confirms the handle: from the right rim the candles
         * are walked back to the first one that reaches the rim's level again.
         */
        private void cup(int sign, int known, double unit) {
            PatternKind kind = sign > 0 ? CUP_AND_HANDLE : INVERTED_CUP_AND_HANDLE;
            if (!wants(kind)) return;
            SwingPoints.Swing handle = p(0), rim = p(1);
            double rimLevel = sign * rim.price();
            double bottom = Double.POSITIVE_INFINITY;
            int bottomIndex = -1;
            int left = -1;
            double depth = 0;
            for (int i = rim.index() - 1; i >= Math.max(0, rim.index() - set.maxFormationBars()); i--) {
                if (!s.valid(i)) return;
                double top = sign > 0 ? s.high(i) : -s.low(i);
                double low = sign > 0 ? s.low(i) : -s.high(i);
                depth = rimLevel - bottom;
                if (rim.index() - i < set.cupMinBars()) {
                    // Too close to be the other rim; a higher candle here means this is no right rim of a cup.
                    if (top > rimLevel) return;
                } else if (bottomIndex >= 0 && top >= rimLevel - 0.15 * depth) {
                    if (top > rimLevel + 0.3 * depth) return;
                    left = i;
                    break;
                }
                if (low < bottom) {
                    bottom = low;
                    bottomIndex = i;
                }
            }
            if (left < 0 || depth < 1.5 * set.minHeightAtr() * unit) return;
            int width = rim.index() - left;
            double position = (bottomIndex - left) / (double) width;
            if (position < 0.25 || position > 0.75) return;
            // Rounded, not a V: at least half of the candles stay in the lowest third (a straight V has about a third).
            int deep = 0;
            for (int i = left + 1; i < rim.index(); i++) {
                if ((sign > 0 ? s.low(i) : -s.high(i)) <= bottom + depth / 3) deep++;
            }
            if (deep * 2 < width) return;
            // A cup is a pause in a rise. After a fall the same dent is only a slow bottom.
            if (!endsAMove(sign, left, rim.index(), rimLevel + 0.3 * depth, rimLevel, depth)) return;
            double handleLevel = sign * handle.price();
            if (handleLevel < rimLevel - set.handleRetrace() * depth || handle.index() - rim.index() > width / 2) return;
            List<Point> points = new ArrayList<>();
            List<Line> lines = new ArrayList<>();
            points.add(new Point(left, sign > 0 ? s.high(left) : s.low(left), "Rand"));
            // The cup's outline: the extreme of each eighth of its width, so the curve follows real prices.
            int slices = Math.min(8, width - 1);
            for (int k = 0; k < slices; k++) {
                int from = left + 1 + k * (width - 1) / slices;
                int to = left + 1 + (k + 1) * (width - 1) / slices;
                int extreme = from;
                for (int i = from; i < to; i++) {
                    if (sign > 0 ? s.low(i) < s.low(extreme) : s.high(i) > s.high(extreme)) extreme = i;
                }
                points.add(new Point(extreme, sign > 0 ? s.low(extreme) : s.high(extreme), extreme == bottomIndex ? "Boden" : ""));
            }
            points.add(point(rim, "Rand"));
            points.add(point(handle, "Henkel"));
            for (int k = 1; k < points.size(); k++) {
                Point from = points.get(k - 1), to = points.get(k);
                lines.add(new Line(from.index(), from.price(), to.index(), to.price(), LineRole.OUTLINE));
            }
            lines.add(new Line(left, rim.price(), known, rim.price(), LineRole.TRIGGER));
            double floor = bottom + depth / 2;
            add(kind, kind.direction(), left, handle.index(), known, points, lines, "",
                    (i, close) -> sign * close > rimLevel ? Outcome.CONFIRM : sign * close < floor ? Outcome.FAIL : Outcome.NONE);
        }
    }
}
