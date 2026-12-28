package com.aresstack.aitrader.application.fundamentals;

import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.FundamentalFigure.Kind;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FundamentalHistoryTest {
    private static final Instant EARLY = Instant.parse("2025-03-01T10:00:00Z");
    private static final Instant LATE = Instant.parse("2026-03-01T10:00:00Z");

    @Test void buildsSeriesOldestFirstInBaseUnitsAndKeepsGaps() {
        FundamentalHistory history = FundamentalHistory.of(List.of(snapshot(LATE, DataAvailability.AVAILABLE,
                figure("Umsatz", "2025", "1.2", "Mrd. EUR", Kind.HISTORICAL),
                figure("Umsatz", "2024", "900", "Mio. EUR", Kind.HISTORICAL),
                figure("Umsatz", "2023", null, "Mio. EUR", Kind.HISTORICAL),
                figure("Umsatz", "2022", "800", "Mio. EUR", Kind.HISTORICAL),
                figure("Marktkapital.", "", "5", "Mrd. EUR", Kind.CURRENT))));
        FundamentalHistory.Series revenue = history.series("Umsatz").orElseThrow();
        assertEquals(List.of(2022, 2024, 2025), revenue.points().stream().map(FundamentalHistory.Point::year).toList(),
                "the year without a value stays a gap");
        assertEquals(0, new BigDecimal("1200000000").compareTo(revenue.point(2025).orElseThrow().value()));
        assertEquals(0, new BigDecimal("900000000").compareTo(revenue.point(2024).orElseThrow().value()));
        assertEquals("EUR", revenue.unit());
        assertTrue(revenue.chartable());
        assertEquals(FundamentalHistory.Group.EARNINGS, revenue.group());
        assertTrue(history.series("Marktkapital.").isEmpty(), "a figure without fiscal years is no series");
    }

    @Test void reportedValueReplacesTheEstimateAndRemembersWhenItWasFirstRead() {
        SecurityFundamentals before = snapshot(EARLY, DataAvailability.AVAILABLE,
                figure("KGV", "2024", "20", "", Kind.HISTORICAL),
                figure("KGV", "2025e", "18", "", Kind.ESTIMATE));
        SecurityFundamentals after = snapshot(LATE, DataAvailability.AVAILABLE,
                figure("KGV", "2024", "20", "", Kind.HISTORICAL),
                figure("KGV", "2025", "17.5", "", Kind.HISTORICAL),
                figure("KGV", "2026e", "16", "", Kind.ESTIMATE));
        FundamentalHistory.Series series = FundamentalHistory.of(List.of(before, after)).series("KGV").orElseThrow();
        FundamentalHistory.Point reported = series.point(2025).orElseThrow();
        assertFalse(reported.estimate());
        assertEquals(0, new BigDecimal("17.5").compareTo(reported.value()));
        assertEquals(LATE, reported.knownSince(), "the reported value was not known while only the estimate existed");
        assertEquals(EARLY, series.point(2024).orElseThrow().knownSince(), "the older snapshot already had it");
        assertTrue(series.point(2026).orElseThrow().estimate());
        assertEquals(FundamentalHistory.Group.VALUATION, series.group());
    }

    @Test void unusableSnapshotsAndSingleValuesAreNotCharted() {
        assertTrue(FundamentalHistory.of(List.of(snapshot(LATE, DataAvailability.UNAVAILABLE))).isEmpty());
        assertTrue(FundamentalHistory.of(List.of()).isEmpty());
        FundamentalHistory history = FundamentalHistory.of(List.of(snapshot(LATE, DataAvailability.AVAILABLE,
                figure("KBV", "2026e", "4.7", "", Kind.ESTIMATE),
                figure("Dividende", "2024", "1.0", "USD", Kind.HISTORICAL),
                figure("Dividende", "2025", "1.1", "EUR", Kind.HISTORICAL))));
        assertFalse(history.series("KBV").orElseThrow().chartable(), "one year is no series");
        FundamentalHistory.Series dividend = history.series("Dividende").orElseThrow();
        assertTrue(dividend.mixedUnits());
        assertFalse(dividend.chartable(), "two currencies are never drawn on one axis");
        assertEquals(FundamentalHistory.Group.DIVIDEND, dividend.group());
    }

    @Test void readsFiscalYears() {
        assertEquals(2024, FundamentalHistory.year("2024"));
        assertEquals(2026, FundamentalHistory.year("2026e"));
        assertEquals(2024, FundamentalHistory.year("2023/24"));
        assertNull(FundamentalHistory.year("aktuell"));
        assertNull(FundamentalHistory.year(""));
    }

    private static FundamentalFigure figure(String label, String period, String value, String unit, Kind kind) {
        return new FundamentalFigure(label, period, value == null ? null : new BigDecimal(value), unit, kind, null);
    }

    private static SecurityFundamentals snapshot(Instant at, DataAvailability availability, FundamentalFigure... figures) {
        return new SecurityFundamentals("DE0000000001", "", "Beispiel SE", at, "Test", "", availability, false, CompanyProfile.empty(),
                List.of(figures), List.of(), null);
    }
}
