package com.aresstack.aitrader.analysis.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.domain.statistics.IndustryCourse;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Puts the course of a share next to the common course of other companies. */
public final class IndustryMeasure {
    /** Trading days of the course. */
    public static final int SESSIONS = 250;
    /** Two companies are no industry. */
    public static final int FEWEST = 3;
    /** One company's jump is not its industry's. */
    private static final double CLIP = 0.2;

    private IndustryMeasure() {
    }

    /**
     * The days are the share's own. It ends on the newest day at least half of the others have, because the days of a
     * market arrive one share after the other, and begins where enough of them are known.
     *
     * @param industry what the others have in common
     */
    public static Optional<IndustryCourse> of(PriceHistory share, String industry, List<PriceHistory> others) {
        int first = Math.max(0, share.size() - 1 - SESSIONS);
        int length = share.size() - first;
        double[] sum = new double[length];
        int[] known = new int[length];
        for (PriceHistory other : others) {
            int before = -1;
            for (int k = 0, at = -1; k < length; k++) {
                int day = share.day(first + k);
                while (at + 1 < other.size() && other.day(at + 1) <= day) at++;
                // Before its first and after its newest day nothing is known of it; in between a day without a price is a day without a change.
                boolean reached = other.size() > 0 && other.day(other.size() - 1) >= day;
                if (k > 0 && before >= 0 && reached) {
                    sum[k] += Math.max(-CLIP, Math.min(CLIP, other.close(at) / other.close(before) - 1));
                    known[k]++;
                }
                before = at;
            }
        }
        int most = Arrays.stream(known).max().orElse(0);
        int last = length - 1;
        while (last > 0 && known[last] * 2 < most) last--;
        int start = last;
        while (start > 0 && known[start] >= FEWEST) start--;
        if (last - start < 1) return Optional.empty();
        List<IndustryCourse.Day> days = new ArrayList<>();
        double level = 100, base = share.close(first + start);
        for (int k = start; k <= last; k++) {
            if (k > start) level *= 1 + sum[k] / known[k];
            days.add(new IndustryCourse.Day(LocalDate.ofEpochDay(share.day(first + k)), share.close(first + k) / base * 100, level));
        }
        return Optional.of(new IndustryCourse(share.isin(), industry, most, days));
    }
}
