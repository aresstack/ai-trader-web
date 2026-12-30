package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.domain.trading.history.PerformanceReport;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The report on finished trades for tests outside of this package. */
public final class TradeFigures {
    private static final Instant START = Instant.parse("2026-01-05T08:00:00Z");

    private TradeFigures() {
    }

    /** @param trades each with the day it was opened, the day it was closed, its stake, its result in euros and the costs in it */
    public static PerformanceReport of(List<String[]> trades) {
        List<PerformanceMetrics.Position> positions = new ArrayList<>();
        for (String[] trade : trades) {
            positions.add(new PerformanceMetrics.Position("DEMO-" + positions.size(), day(trade[0]), day(trade[1]), new BigDecimal(trade[2]),
                    new BigDecimal(trade[3]), Optional.of(new BigDecimal(trade[4]))));
        }
        return PerformanceMetrics.report(PerformanceReport.Origin.SIMULATED, Optional.empty(), "EUR", positions, 0, Optional.empty(), List.of());
    }

    private static Instant day(String number) {
        return START.plusSeconds(86_400L * Integer.parseInt(number));
    }
}
