package com.aresstack.aitrader.analysis.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Market breadth of a group, computed from all its available members and never from a list that
 * was already filtered for losers. Counter, denominator and coverage are part of the result.
 *
 * @param falling    members with a negative return among the comparable ones (the counter)
 * @param comparable members whose return covers the same session, window, basis and currency (the denominator)
 * @param members    all members known for the group
 * @param median     median return of the comparable members in percent, null without any
 * @param frame      a return that stands for the compared session, window, basis and currency, null without any
 */
public record Breadth(int falling, int comparable, int members, BigDecimal median, PeriodReturn frame) {
    private static final MathContext PRECISION = MathContext.DECIMAL64;

    /** Share of falling members in percent of the comparable ones; empty when nothing is comparable. */
    public Optional<BigDecimal> fallingShare() {
        if (comparable == 0) return Optional.empty();
        return Optional.of(BigDecimal.valueOf(falling).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(comparable), 4, RoundingMode.HALF_UP).stripTrailingZeros());
    }

    /** Comparable members in percent of all members; empty for a group without members. */
    public Optional<BigDecimal> coverage() {
        if (members == 0) return Optional.empty();
        return Optional.of(BigDecimal.valueOf(comparable).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(members), 4, RoundingMode.HALF_UP).stripTrailingZeros());
    }

    public Optional<BigDecimal> medianReturn() {
        return Optional.ofNullable(median);
    }

    /** Breadth over all members. */
    public static Breadth of(List<SectorStock> members, ReturnPeriod period) {
        return of(members, period, null);
    }

    /**
     * Breadth over the members without one stock: the median of the others shows the group
     * without the weight of the selected stock, which helps with index heavyweights.
     *
     * @param withoutSymbol symbol left out, null for none
     */
    public static Breadth of(List<SectorStock> members, ReturnPeriod period, String withoutSymbol) {
        List<SectorStock> counted = members.stream()
                .filter(stock -> withoutSymbol == null || !stock.symbol().equalsIgnoreCase(withoutSymbol)).toList();
        List<PeriodReturn> returns = new ArrayList<>();
        for (SectorStock stock : counted) stock.performance(period).ifPresent(returns::add);
        PeriodReturn frame = frame(returns);
        if (frame == null) return new Breadth(0, 0, counted.size(), null, null);
        List<BigDecimal> values = new ArrayList<>();
        int falling = 0;
        for (PeriodReturn value : returns) {
            if (RelativePerformance.obstacle(value, frame).isPresent()) continue;
            values.add(value.percent());
            if (value.falling()) falling++;
        }
        return new Breadth(falling, values.size(), counted.size(), median(values), values.isEmpty() ? null : frame);
    }

    /** The most frequent combination of session, window, basis and currency; ties go to the newest session. */
    private static PeriodReturn frame(List<PeriodReturn> returns) {
        Map<List<Object>, Integer> counts = new HashMap<>();
        Map<List<Object>, PeriodReturn> samples = new HashMap<>();
        for (PeriodReturn value : returns) {
            if (value.session() == null) continue;
            List<Object> key = java.util.Arrays.asList(value.session(), value.from(), value.basis(), value.currency());
            counts.merge(key, 1, Integer::sum);
            samples.putIfAbsent(key, value);
        }
        PeriodReturn best = null;
        int bestCount = 0;
        for (Map.Entry<List<Object>, Integer> entry : counts.entrySet()) {
            PeriodReturn sample = samples.get(entry.getKey());
            if (entry.getValue() > bestCount || entry.getValue() == bestCount && best != null
                    && sample.session().isAfter(best.session())) {
                best = sample;
                bestCount = entry.getValue();
            }
        }
        return best;
    }

    static BigDecimal median(List<BigDecimal> values) {
        if (values.isEmpty()) return null;
        List<BigDecimal> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) return sorted.get(middle);
        return sorted.get(middle - 1).add(sorted.get(middle)).divide(BigDecimal.valueOf(2), PRECISION);
    }
}
