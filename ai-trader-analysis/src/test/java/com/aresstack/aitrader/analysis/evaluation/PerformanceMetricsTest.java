package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceMetricsTest {
    private static final Instant START = Instant.parse("2026-01-05T08:00:00Z");

    private static PerformanceMetrics.Position position(String key, int fromDay, int toDay, String stake, String result, String costs) {
        return new PerformanceMetrics.Position(key, START.plusSeconds(86_400L * fromDay), START.plusSeconds(86_400L * toDay), new BigDecimal(stake),
                new BigDecimal(result), Optional.ofNullable(costs).map(BigDecimal::new));
    }

    private static PerformanceReport report(List<PerformanceMetrics.Position> positions) {
        return PerformanceMetrics.report(PerformanceReport.Origin.SIMULATED, Optional.empty(), "EUR", positions, 2, Optional.empty(), List.of());
    }

    @Test void keyFiguresOfAMixedSet() {
        PerformanceReport report = report(List.of(
                position("A", 0, 2, "1000", "100", "3.90"),
                position("A", 1, 4, "500", "-50", "3.90"),
                position("B", 5, 6, "800", "30", "0"),
                position("B", 8, 9, "200", "0", "0")));

        assertTrue(Money.eur("80").sameValue(report.netProfit()));
        assertTrue(Money.eur("20").sameValue(report.averageResult().orElseThrow()));
        assertEquals(2, report.wins());
        assertEquals(1, report.losses());
        assertEquals(1, report.neutral());
        assertEquals(3, report.decided());
        assertEquals(new BigDecimal("0.6667"), report.hitRate().orElseThrow());
        assertTrue(Money.eur("65").sameValue(report.averageWin().orElseThrow()));
        assertTrue(Money.eur("-50").sameValue(report.averageLoss().orElseThrow()));
        assertEquals(new BigDecimal("2.6000"), report.profitFactor().orElseThrow());
        assertTrue(Money.eur("50").sameValue(report.maxDrawdown().orElseThrow()));
        // A and its overlapping second position bind 1,500 at once.
        assertTrue(Money.eur("1500").sameValue(report.capitalBound().orElseThrow()));
        // Costs 7.80 on a result of 87.80 before costs.
        assertEquals(new BigDecimal("8.88"), report.costShare().orElseThrow());
        // The two overlapping positions on A count once.
        assertEquals(3, report.independentPositions());
        assertEquals(2, report.skippedSignals());
        assertTrue(Money.eur("-20").sameValue(report.withoutLargest().orElseThrow()));
        assertTrue(Finding.contains(report.findings(), Finding.Codes.SMALL_SAMPLE));
    }

    @Test void withoutPositionsNothingIsInvented() {
        PerformanceReport report = report(List.of());
        assertEquals(0, report.netProfit().signum());
        assertEquals(Optional.empty(), report.hitRate());
        assertEquals(Optional.empty(), report.profitFactor());
        assertEquals(Optional.empty(), report.maxDrawdown());
        assertEquals(Optional.empty(), report.withoutLargest());
        assertEquals(Optional.empty(), report.costShare());
        assertFalse(Finding.contains(report.findings(), Finding.Codes.SMALL_SAMPLE));
    }

    @Test void unknownCostsOfOnePositionLeaveTheCostShareEmpty() {
        PerformanceReport report = report(List.of(position("A", 0, 1, "100", "10", "1"), position("B", 2, 3, "100", "10", null)));
        assertEquals(Optional.empty(), report.costShare());
    }

    @Test void capitalFreedByAClosingPositionIsNotCountedTwice() {
        PerformanceReport report = report(List.of(position("A", 0, 2, "1000", "10", "0"), position("B", 2, 4, "1000", "10", "0")));
        assertTrue(Money.eur("1000").sameValue(report.capitalBound().orElseThrow()));
    }

    @ParameterizedTest
    @CsvSource({"19, true, false", "20, false, true", "30, false, true"})
    void fromTwentyPositionsOnTheReportIsAnInterimReviewAndNeverAPass(int count, boolean small, boolean interim) {
        List<PerformanceMetrics.Position> positions = new ArrayList<>();
        for (int i = 0; i < count; i++) positions.add(position("K" + i, i, i + 1, "100", i % 2 == 0 ? "10" : "-5", "0"));
        PerformanceReport report = report(positions);
        assertEquals(small, Finding.contains(report.findings(), Finding.Codes.SMALL_SAMPLE));
        assertEquals(interim, Finding.contains(report.findings(), PerformanceMetrics.INTERIM_REPORT));
        assertTrue(report.findings().stream().noneMatch(Finding::blocks));
    }

    @Test void allLossesStayInTheFigures() {
        PerformanceReport report = report(List.of(position("A", 0, 1, "100", "-40", "0"), position("B", 2, 3, "100", "-60", "0")));
        assertTrue(Money.eur("-100").sameValue(report.netProfit()));
        assertEquals(BigDecimal.ZERO.setScale(4), report.hitRate().orElseThrow());
        assertEquals(0, new BigDecimal("0").compareTo(report.profitFactor().orElseThrow()));
        assertTrue(Money.eur("100").sameValue(report.maxDrawdown().orElseThrow()));
        assertTrue(Money.eur("-40").sameValue(report.withoutLargest().orElseThrow()));
    }
}
