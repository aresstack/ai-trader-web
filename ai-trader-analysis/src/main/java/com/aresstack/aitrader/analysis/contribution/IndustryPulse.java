package com.aresstack.aitrader.analysis.contribution;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Whether an industry of the index is moving as a whole over a span of columns. One large share
 * alone is not an industry: an industry counts as rising or falling only when its average move
 * is beyond the threshold and at least two thirds of its members with a price go the same way.
 * It shows what moves together, never why.
 *
 * @param mean    average move of the members in percent, by index weight when weights are known
 * @param points  summed contribution to the index in points; {@code NaN} without weights
 * @param members members with a price in the span, of which {@code rising} and {@code falling}
 */
public record IndustryPulse(String group, Direction direction, int members, int rising, int falling, double mean, double points) {
    public enum Direction { UP, DOWN, FLAT }

    /** A move of a single member below this many percent counts as standing still. */
    private static final double STILL = 0.02;

    /** One share says nothing about its industry. */
    public boolean single() {
        return members == 1;
    }

    /** The average is beyond the threshold but the members do not agree. */
    public boolean mixed(double threshold) {
        return direction == Direction.FLAT && Math.abs(mean) > threshold;
    }

    /**
     * The industries of the matrix over the columns {@code from..to}, the one with the largest
     * influence first. Members without an industry or without a price in the span are left out.
     *
     * @param threshold average move in percent below which an industry counts as unchanged
     */
    public static List<IndustryPulse> of(ContributionMatrix matrix, int from, int to, double threshold) {
        Map<String, List<ContributionMatrix.Row>> groups = new LinkedHashMap<>();
        for (ContributionMatrix.Row row : matrix.rows()) {
            if (!row.member().group().isBlank()) groups.computeIfAbsent(row.member().group(), name -> new ArrayList<>()).add(row);
        }
        List<IndustryPulse> result = new ArrayList<>();
        for (Map.Entry<String, List<ContributionMatrix.Row>> entry : groups.entrySet()) {
            int known = 0;
            int rising = 0;
            int falling = 0;
            double weighted = 0;
            double weightSum = 0;
            double plain = 0;
            double points = 0;
            boolean anyPoints = false;
            for (ContributionMatrix.Row row : entry.getValue()) {
                double move = matrix.cumulative(row, from, to, ContributionMatrix.Unit.PERCENT);
                if (Double.isNaN(move)) continue;
                known++;
                plain += move;
                if (move > STILL) rising++;
                else if (move < -STILL) falling++;
                if (!Double.isNaN(row.weight()) && row.weight() > 0) {
                    weighted += move * row.weight();
                    weightSum += row.weight();
                }
                double part = matrix.cumulative(row, from, to, ContributionMatrix.Unit.POINTS);
                if (!Double.isNaN(part)) {
                    points += part;
                    anyPoints = true;
                }
            }
            if (known == 0) continue;
            double mean = weightSum > 0 ? weighted / weightSum : plain / known;
            int needed = known == 1 ? 1 : (int) Math.ceil(known * 2 / 3.0);
            Direction direction = mean > threshold && rising >= needed ? Direction.UP
                    : mean < -threshold && falling >= needed ? Direction.DOWN : Direction.FLAT;
            result.add(new IndustryPulse(entry.getKey(), direction, known, rising, falling, mean, anyPoints ? points : Double.NaN));
        }
        result.sort(Comparator.comparingDouble((IndustryPulse pulse) -> -Math.abs(Double.isNaN(pulse.points()) ? pulse.mean() : pulse.points()))
                .thenComparing(IndustryPulse::group));
        return result;
    }
}
