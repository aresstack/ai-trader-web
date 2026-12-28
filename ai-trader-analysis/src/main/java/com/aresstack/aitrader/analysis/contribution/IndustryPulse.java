package com.aresstack.aitrader.analysis.contribution;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Whether an industry of the index is moving over a span of columns, measured against its own
 * usual fluctuation and against the rest of the index. It works from a single member on and
 * shows what moves together, never why.
 *
 * <p>Three figures, each in units an investor can read:
 * <ul>
 * <li><b>Strength</b>: the industry's move in the span divided by what it usually moves in a
 *     span of that length (standard deviation of its interval returns times the square root of
 *     the number of intervals). Within {@link #NOISE} it is ordinary noise and counts as unchanged.</li>
 * <li><b>Own move</b>: the same for the difference to the rest of the index. It tells an
 *     industry that breaks away from one that merely goes with the market.</li>
 * <li><b>Together</b>: how uniformly the members move, each measured in its own usual
 *     fluctuation so a large and a small share count alike: 1 when all go the same way, near 0
 *     when they cancel out. With one member it is 1 and says nothing.</li>
 * </ul>
 *
 * @param move         move of the industry over the span in percent, by index weight when weights are known
 * @param strength     {@code move} in usual fluctuations of the industry; {@code NaN} when there is too little history to tell
 * @param relative     {@code move} minus the move of the rest of the index, in percentage points
 * @param ownStrength  {@code relative} in usual fluctuations of that difference; {@code NaN} without history or without a rest
 * @param together     uniformity of the members between 0 and 1
 * @param carriedBy    name of the one member that makes up most of the move of an industry with several members, else empty
 * @param points       summed contribution to the index in points; {@code NaN} without weights
 * @param members      members with a price in the span, of which {@code rising} and {@code falling}
 */
public record IndustryPulse(String group, Direction direction, int members, int rising, int falling, double move, double strength,
                            double relative, double ownStrength, double together, String carriedBy, double points) {
    public enum Direction { UP, DOWN, FLAT }

    /** Moves within this many usual fluctuations are noise. */
    public static final double NOISE = 1.5;
    /** Intervals of history needed before the usual fluctuation means anything. */
    static final int MIN_HISTORY = 20;
    /** Below this uniformity the members of an industry pull in different directions. */
    public static final double DIVIDED = 0.5;
    /** A member that makes up this share of an industry's move carries it alone. */
    private static final double CARRIED = 0.8;
    /** A move of a single member below this many percent counts as standing still. */
    private static final double STILL = 0.02;

    /** One share stands for its industry here; there is no second one to confirm it. */
    public boolean single() {
        return members == 1;
    }

    /** The industry moves on its own, not just with the market. */
    public boolean breaksAway() {
        return !Double.isNaN(ownStrength) && Math.abs(ownStrength) > NOISE && Math.abs(relative) > STILL && direction != Direction.FLAT;
    }

    /** Several members that do not agree on a direction. */
    public boolean divided() {
        return members > 1 && together < DIVIDED;
    }

    /**
     * The industries of the matrix over the columns {@code from..to}, the strongest first.
     * Members without an industry count only towards the rest of the index.
     *
     * @param fallback move in percent that counts as a move when there is too little history
     */
    public static List<IndustryPulse> of(ContributionMatrix matrix, int from, int to, double fallback) {
        int first = Math.max(1, Math.min(from, to));
        int last = Math.min(matrix.columns() - 1, Math.max(from, to));
        Map<String, List<ContributionMatrix.Row>> groups = new LinkedHashMap<>();
        for (ContributionMatrix.Row row : matrix.rows()) {
            if (!row.member().group().isBlank()) groups.computeIfAbsent(row.member().group(), name -> new ArrayList<>()).add(row);
        }
        List<IndustryPulse> result = new ArrayList<>();
        if (last < first) return result;
        int span = last - first + 1;
        for (Map.Entry<String, List<ContributionMatrix.Row>> entry : groups.entrySet()) {
            List<ContributionMatrix.Row> own = entry.getValue();
            List<ContributionMatrix.Row> rest = matrix.rows().stream().filter(row -> !own.contains(row)).toList();
            double[] series = series(matrix, own);
            double[] others = series(matrix, rest);
            double move = sum(series, first, last);
            if (Double.isNaN(move)) continue;
            boolean byWeight = weighted(own);
            int known = 0;
            int rising = 0;
            int falling = 0;
            double points = 0;
            boolean anyPoints = false;
            double signed = 0;
            double absolute = 0;
            double largest = 0;
            String largestName = "";
            for (ContributionMatrix.Row row : own) {
                double memberMove = sum(row, first, last);
                if (Double.isNaN(memberMove)) continue;
                known++;
                if (memberMove > STILL) rising++;
                else if (memberMove < -STILL) falling++;
                // Each member in its own usual fluctuation: a calm heavyweight and a jumpy small share count alike.
                double usual = usual(values(row, matrix.columns()), matrix);
                double scaled = Double.isNaN(usual) || usual == 0 ? memberMove : memberMove / usual;
                signed += scaled;
                absolute += Math.abs(scaled);
                double share = Math.abs(memberMove * (byWeight ? row.weight() : 1));
                if (share > largest) {
                    largest = share;
                    largestName = row.member().name();
                }
                double part = matrix.cumulative(row, first, last, ContributionMatrix.Unit.POINTS);
                if (!Double.isNaN(part)) {
                    points += part;
                    anyPoints = true;
                }
            }
            if (known == 0) continue;
            double total = 0;
            for (ContributionMatrix.Row row : own) {
                double memberMove = sum(row, first, last);
                if (!Double.isNaN(memberMove)) total += Math.abs(memberMove * (byWeight ? row.weight() : 1));
            }
            double together = absolute == 0 ? 1 : Math.abs(signed) / absolute;
            String carriedBy = known > 1 && total > 0 && largest / total >= CARRIED ? largestName : "";
            double usual = usual(series, matrix);
            double strength = Double.isNaN(usual) || usual == 0 ? Double.NaN : move / (usual * Math.sqrt(span));
            double restMove = sum(others, first, last);
            double relative = Double.isNaN(restMove) ? Double.NaN : move - restMove;
            double shownRelative = Double.isNaN(restMove) ? Double.NaN : percent(move) - percent(restMove);
            double[] difference = new double[series.length];
            for (int i = 0; i < series.length; i++) difference[i] = series[i] - others[i];
            double usualDifference = usual(difference, matrix);
            double ownStrength = Double.isNaN(relative) || Double.isNaN(usualDifference) || usualDifference == 0 ? Double.NaN
                    : relative / (usualDifference * Math.sqrt(span));
            // Beyond the noise and of a size worth a look: a third of the fixed threshold at least.
            double shownMove = percent(move);
            boolean moved = Double.isNaN(strength) ? Math.abs(shownMove) > fallback : Math.abs(strength) > NOISE && Math.abs(shownMove) > fallback / 3;
            Direction direction = !moved ? Direction.FLAT : move > 0 ? Direction.UP : Direction.DOWN;
            result.add(new IndustryPulse(entry.getKey(), direction, known, rising, falling, shownMove, strength, shownRelative, ownStrength, together,
                    carriedBy, anyPoints ? points : Double.NaN));
        }
        result.sort(Comparator.comparingDouble((IndustryPulse pulse) -> -Math.abs(Double.isNaN(pulse.points()) ? pulse.move() : pulse.points()))
                .thenComparing(IndustryPulse::group));
        return result;
    }

    /**
     * Interval returns are added up as logarithmic returns, so that 100, 110, 99 is minus one
     * percent and not zero; {@link #percent} turns a sum back into an ordinary percentage.
     */
    private static double log(double percent) {
        return Double.isNaN(percent) || percent <= -100 ? Double.NaN : Math.log1p(percent / 100) * 100;
    }

    private static double percent(double logSum) {
        return Double.isNaN(logSum) ? Double.NaN : Math.expm1(logSum / 100) * 100;
    }

    /** Whether every one of the rows has a weight: only then weights are used, never mixed with "each alike". */
    private static boolean weighted(List<ContributionMatrix.Row> rows) {
        return !rows.isEmpty() && rows.stream().allMatch(row -> !Double.isNaN(row.weight()) && row.weight() > 0);
    }

    private static double[] values(ContributionMatrix.Row row, int columns) {
        double[] values = new double[columns];
        for (int i = 0; i < columns; i++) values[i] = i == 0 ? Double.NaN : log(row.value(i, ContributionMatrix.Unit.PERCENT));
        return values;
    }

    /**
     * Return of a group of members per column in percent: the average of the members that have
     * one, by index weight when every one of them has a weight, else each member alike.
     */
    private static double[] series(ContributionMatrix matrix, List<ContributionMatrix.Row> rows) {
        boolean weighted = weighted(rows);
        double[] series = new double[matrix.columns()];
        for (int i = 0; i < series.length; i++) {
            double sum = 0;
            double weights = 0;
            if (i > 0) {
                for (ContributionMatrix.Row row : rows) {
                    double value = row.value(i, ContributionMatrix.Unit.PERCENT);
                    if (Double.isNaN(value)) continue;
                    double weight = weighted ? row.weight() : 1;
                    sum += value * weight;
                    weights += weight;
                }
            }
            // average the members first, then take the logarithm: plus ten and minus ten percent is unchanged
            series[i] = weights == 0 ? Double.NaN : log(sum / weights);
        }
        return series;
    }

    private static double sum(double[] series, int first, int last) {
        double sum = 0;
        boolean any = false;
        for (int i = first; i <= last; i++) {
            if (Double.isNaN(series[i])) continue;
            sum += series[i];
            any = true;
        }
        return any ? sum : Double.NaN;
    }

    private static double sum(ContributionMatrix.Row row, int first, int last) {
        double sum = 0;
        boolean any = false;
        for (int i = first; i <= last; i++) {
            double value = log(row.value(i, ContributionMatrix.Unit.PERCENT));
            if (Double.isNaN(value)) continue;
            sum += value;
            any = true;
        }
        return any ? sum : Double.NaN;
    }

    /**
     * Usual size of one interval's return: the root of the mean square, so a steady drift counts
     * as movement too. Columns after a trading pause are left out, they hold the opening gap.
     * {@code NaN} with too little history.
     */
    private static double usual(double[] series, ContributionMatrix matrix) {
        double squares = 0;
        int count = 0;
        for (int i = 1; i < series.length; i++) {
            if (Double.isNaN(series[i]) || matrix.opensAfterGap(i)) continue;
            squares += series[i] * series[i];
            count++;
        }
        return count < MIN_HISTORY ? Double.NaN : Math.sqrt(squares / count);
    }
}
