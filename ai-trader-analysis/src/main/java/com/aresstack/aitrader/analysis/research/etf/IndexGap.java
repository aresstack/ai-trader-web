package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * How far a fund ended a year behind its index or ahead of it, in percentage points. That shows better than the stated charges what
 * a fund costs, because it contains everything else as well.
 *
 * <p>Where the index is known as a course that includes the dividends, the two are compared directly. For most indexes there is no
 * free course of that kind. Then the index is estimated from the funds that follow it: what a fund earned plus what it charged is
 * about what the index did, and the middle of several funds is close to it. One day alone would say little, because the last trades
 * of two funds are minutes apart; the year is therefore measured from each of the last {@value #DAYS} trading days.
 *
 * @param points    percentage points a year; negative when the fund stayed behind
 * @param estimated true when the index was estimated from funds
 * @param funds     how many funds the estimate comes from; 0 when the index itself was compared
 */
public record IndexGap(double points, boolean estimated, int funds) {
    /** The years that are averaged. */
    static final int DAYS = 20;
    /** With fewer days in common nothing is said. */
    private static final int LEAST_DAYS = 10;
    /** Fewer funds would mostly compare a fund with itself. */
    public static final int LEAST_FUNDS = 3;

    /** @param charges ongoing charges in percent a year */
    public record Peer(FundCourse course, double charges) {
    }

    /** Against the course of the index itself, which must include dividends as the fund does; empty without a year in common. */
    public static Optional<IndexGap> measured(FundCourse fund, FundCourse index) {
        double[] gaps = new double[DAYS];
        int found = 0;
        for (int at = fund.size() - 1; at >= 0 && found < DAYS; at--) {
            double own = year(fund, fund.day(at)), other = year(index, fund.day(at));
            if (Double.isNaN(own) || Double.isNaN(other)) continue;
            gaps[found++] = own - other;
        }
        return found < LEAST_DAYS ? Optional.empty() : Optional.of(new IndexGap(Arrays.stream(gaps, 0, found).average().orElseThrow(), false, 0));
    }

    /**
     * Against what the funds on the same index say about it.
     *
     * @param peers all funds on the index that keep their earnings, the fund itself among them
     */
    public static Optional<IndexGap> estimated(FundCourse fund, List<Peer> peers) {
        double sum = 0;
        int days = 0, fewest = Integer.MAX_VALUE;
        for (int at = fund.size() - 1; at >= 0 && days < DAYS; at--) {
            LocalDate day = fund.day(at);
            double own = year(fund, day);
            if (Double.isNaN(own)) break;
            List<Double> before = new ArrayList<>();
            for (Peer peer : peers) {
                double earned = year(peer.course(), day);
                if (!Double.isNaN(earned)) before.add(earned + peer.charges());
            }
            if (before.size() < LEAST_FUNDS) continue;
            sum += own - middle(before);
            fewest = Math.min(fewest, before.size());
            days++;
        }
        return days < LEAST_DAYS ? Optional.empty() : Optional.of(new IndexGap(sum / days, true, fewest));
    }

    /** Percent earned in the year up to a day on which there was a price; NaN when there was none. */
    private static double year(FundCourse course, LocalDate day) {
        int to = course.on(day);
        if (to < 0 || !course.day(to).equals(day)) return Double.NaN;
        LocalDate from = Span.YEAR.before(day);
        int at = course.on(from);
        // A price that is weeks old belongs to a fund that hardly trades; its year would begin somewhere else.
        if (at < 0 || course.day(at).isBefore(from.minusDays(7))) return Double.NaN;
        return (course.close(to) / course.close(at) - 1) * 100;
    }

    private static double middle(List<Double> values) {
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        int half = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[half] : (sorted[half - 1] + sorted[half]) / 2;
    }
}
