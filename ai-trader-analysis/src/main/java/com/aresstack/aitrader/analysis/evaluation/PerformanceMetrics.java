package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.RunId;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The key figures of a set of finished positions. One calculation serves the real history and
 * every simulated run, so both are measured alike; their results are still never added.
 * Positions without a result (open, indeterminate, fee unknown) are counted in the findings and
 * left out of every figure: nothing is assumed for them and no loss is dropped.
 */
final class PerformanceMetrics {
    static final String INTERIM_REPORT = "INTERIM_REPORT";
    static final String NOT_COUNTED = "POSITIONS_NOT_COUNTED";

    /**
     * One finished position.
     *
     * @param key    what must not overlap for two positions to count as independent: the underlying, else the instrument
     * @param stake  capital bound from {@code opened} to {@code closed}; {@code null} when it is not known in the report's currency
     * @param result net result
     * @param costs  costs contained in the result; empty when they are not known
     */
    record Position(String key, Instant opened, Instant closed, BigDecimal stake, BigDecimal result, Optional<BigDecimal> costs) {
    }

    private PerformanceMetrics() {
    }

    static PerformanceReport report(PerformanceReport.Origin origin, Optional<RunId> run, String currency, List<Position> positions,
                                    int skippedSignals, Optional<Money> benchmark, List<Finding> findings) {
        List<Finding> all = new ArrayList<>(findings);
        List<Position> byClose = new ArrayList<>(positions);
        byClose.sort(Comparator.comparing(Position::closed).thenComparing(Position::opened));
        BigDecimal net = BigDecimal.ZERO;
        BigDecimal winSum = BigDecimal.ZERO;
        BigDecimal lossSum = BigDecimal.ZERO;
        int wins = 0;
        int losses = 0;
        int neutral = 0;
        BigDecimal peak = BigDecimal.ZERO;
        BigDecimal drawdown = BigDecimal.ZERO;
        BigDecimal largest = null;
        BigDecimal costs = BigDecimal.ZERO;
        boolean costsKnown = !byClose.isEmpty();
        for (Position position : byClose) {
            BigDecimal result = position.result();
            net = net.add(result);
            if (result.signum() > 0) {
                wins++;
                winSum = winSum.add(result);
            } else if (result.signum() < 0) {
                losses++;
                lossSum = lossSum.add(result.negate());
            } else {
                neutral++;
            }
            peak = peak.max(net);
            drawdown = drawdown.max(peak.subtract(net));
            if (largest == null || result.abs().compareTo(largest.abs()) > 0) largest = result;
            if (position.costs().isPresent()) costs = costs.add(position.costs().get());
            else costsKnown = false;
        }
        int decided = wins + losses;
        int count = byClose.size();
        Optional<BigDecimal> hitRate = decided == 0 ? Optional.empty()
                : Optional.of(BigDecimal.valueOf(wins).divide(BigDecimal.valueOf(decided), 4, RoundingMode.HALF_UP));
        Optional<BigDecimal> profitFactor = lossSum.signum() == 0 ? Optional.empty()
                : Optional.of(winSum.divide(lossSum, 4, RoundingMode.HALF_UP));
        // Costs relative to the result before costs; without a gross result there is no share.
        BigDecimal gross = net.add(costs);
        Optional<BigDecimal> costShare = !costsKnown || gross.signum() == 0 ? Optional.empty()
                : Optional.of(costs.multiply(BigDecimal.valueOf(100)).divide(gross.abs(), 2, RoundingMode.HALF_UP));
        if (count > 0 && count < PerformanceReport.INTERIM_REPORT_FROM) {
            all.add(Finding.info(Finding.Codes.SMALL_SAMPLE, count + " abgeschlossene Positionen: zu wenige für eine Aussage. Ab "
                    + PerformanceReport.INTERIM_REPORT_FROM + " Fällen folgt ein Zwischenbericht."));
        } else if (count >= PerformanceReport.INTERIM_REPORT_FROM) {
            all.add(Finding.info(INTERIM_REPORT, "Zwischenbericht über " + count + " Positionen. Er ist eine Durchsicht und kein Bestehen."));
        }
        BigDecimal largestResult = largest;
        return new PerformanceReport(origin, run, new Money(net, currency),
                count == 0 ? Optional.empty() : Optional.of(new Money(net.divide(BigDecimal.valueOf(count), MathContext.DECIMAL64), currency).toCents()),
                wins, losses, neutral, decided, hitRate,
                wins == 0 ? Optional.empty() : Optional.of(new Money(winSum.divide(BigDecimal.valueOf(wins), MathContext.DECIMAL64), currency).toCents()),
                losses == 0 ? Optional.empty() : Optional.of(new Money(lossSum.negate().divide(BigDecimal.valueOf(losses), MathContext.DECIMAL64), currency).toCents()),
                profitFactor, count == 0 ? Optional.empty() : Optional.of(new Money(drawdown, currency)),
                count == 0 || byClose.stream().anyMatch(position -> position.stake() == null) ? Optional.empty()
                        : Optional.of(new Money(capitalBound(byClose), currency)), costShare,
                independent(byClose), skippedSignals,
                largestResult == null ? Optional.empty() : Optional.of(new Money(net.subtract(largestResult), currency)), benchmark, all);
    }

    /** Largest sum of stakes held at one moment. A position closed at a moment frees its capital before the next one binds it. */
    private static BigDecimal capitalBound(List<Position> positions) {
        record Change(Instant at, int order, BigDecimal amount) {
        }
        List<Change> changes = new ArrayList<>();
        for (Position position : positions) {
            changes.add(new Change(position.opened(), 1, position.stake()));
            changes.add(new Change(position.closed(), position.closed().equals(position.opened()) ? 2 : 0, position.stake().negate()));
        }
        changes.sort(Comparator.comparing(Change::at).thenComparing(Change::order));
        BigDecimal bound = BigDecimal.ZERO;
        BigDecimal most = BigDecimal.ZERO;
        for (Change change : changes) {
            bound = bound.add(change.amount());
            most = most.max(bound);
        }
        return most;
    }

    /** Positions on the same key that overlap in time count once. */
    private static int independent(List<Position> positions) {
        Map<String, List<Position>> byKey = new LinkedHashMap<>();
        for (Position position : positions) byKey.computeIfAbsent(position.key(), key -> new ArrayList<>()).add(position);
        int count = 0;
        for (List<Position> same : byKey.values()) {
            same.sort(Comparator.comparing(Position::opened));
            Instant coveredUntil = null;
            for (Position position : same) {
                if (coveredUntil == null || position.opened().isAfter(coveredUntil)) count++;
                if (coveredUntil == null || position.closed().isAfter(coveredUntil)) coveredUntil = position.closed();
            }
        }
        return count;
    }
}
