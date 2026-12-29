package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.FundamentalFigure.Kind;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FundamentalIndicatorsTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private final IndicatorEngine engine = new Ta4jIndicatorEngine();

    @Test void holdsEachFiscalYearFlatAndKeepsEstimatesApart() {
        FundamentalHistory history = history(
                figure("Umsatz", "2023", "30", "Mrd. EUR", Kind.HISTORICAL),
                figure("Umsatz", "2025", "36", "Mrd. EUR", Kind.HISTORICAL),
                figure("Umsatz", "2026e", "40", "Mrd. EUR", Kind.ESTIMATE),
                figure("Umsatzrendite", "2025", "12", "%", Kind.HISTORICAL));
        List<Candle> candles = List.of(candle(2023, 6, 1), candle(2023, 12, 29), candle(2024, 3, 1), candle(2025, 1, 2), candle(2026, 2, 2));
        IndicatorResult result = engine.compute(IndicatorSpec.of(IndicatorType.FUND_REVENUE), candles,
                new IndicatorContext(List.of(), ZONE, history));
        double[] reported = result.line("value").orElseThrow().values();
        double[] estimate = result.line("estimate").orElseThrow().values();
        assertEquals(30e9, reported[0], 1);
        assertEquals(30e9, reported[1], 1);
        assertTrue(Double.isNaN(reported[2]), "a year the provider did not state stays empty");
        assertEquals(36e9, reported[3], 1);
        assertTrue(Double.isNaN(reported[4]), "an estimate is not a reported value");
        assertEquals(40e9, estimate[4], 1);
        assertTrue(Double.isNaN(estimate[3]));
        assertEquals("Umsatz EUR", result.line("value").orElseThrow().label());
        assertEquals(0, result.warmUp());
    }

    @Test void aFigureTheSecurityLacksHasEmptyLines() {
        FundamentalHistory history = history(figure("Umsatz", "2025", "36", "Mrd. EUR", Kind.HISTORICAL));
        assertTrue(FundamentalIndicators.available(IndicatorType.FUND_REVENUE, history));
        assertFalse(FundamentalIndicators.available(IndicatorType.FUND_PE, history));
        assertFalse(FundamentalIndicators.available(IndicatorType.FUND_REVENUE, FundamentalHistory.empty()));
        assertFalse(FundamentalIndicators.available(IndicatorType.RSI, history));
        IndicatorResult result = engine.compute(IndicatorSpec.of(IndicatorType.FUND_PE), List.of(candle(2025, 1, 2)));
        assertEquals(2, result.lines().size());
        assertTrue(Double.isNaN(result.line("value").orElseThrow().at(0)));
    }

    @Test void findsTheProvidersRows() {
        FundamentalHistory history = history(
                figure("Ergebnisse je Aktie netto", "2025", "6.14", "EUR", Kind.HISTORICAL),
                figure("Jahresüberschuss", "2025", "7.2", "Mrd. EUR", Kind.HISTORICAL),
                figure("Dividende Stammaktien", "2025", "2.5", "EUR", Kind.HISTORICAL),
                figure("Dividendenrendite", "2025", "1.4", "%", Kind.HISTORICAL),
                figure("Eigenkapitalquote", "2025", "62.7", "%", Kind.HISTORICAL),
                figure("KGV", "2026e", "25.2", "", Kind.ESTIMATE));
        assertEquals("Ergebnisse je Aktie netto", FundamentalIndicators.series(IndicatorType.FUND_EPS, history).orElseThrow().label());
        assertEquals("Jahresüberschuss", FundamentalIndicators.series(IndicatorType.FUND_NET_INCOME, history).orElseThrow().label());
        assertEquals("Dividende Stammaktien", FundamentalIndicators.series(IndicatorType.FUND_DIVIDEND, history).orElseThrow().label());
        assertEquals("Dividendenrendite", FundamentalIndicators.series(IndicatorType.FUND_DIVIDEND_YIELD, history).orElseThrow().label());
        assertEquals("Eigenkapitalquote", FundamentalIndicators.series(IndicatorType.FUND_EQUITY_RATIO, history).orElseThrow().label());
        assertEquals("KGV", FundamentalIndicators.series(IndicatorType.FUND_PE, history).orElseThrow().label());
    }

    private static Candle candle(int year, int month, int day) {
        BigDecimal price = BigDecimal.TEN;
        return new Candle(LocalDate.of(year, month, day).atTime(12, 0).atZone(ZONE).toInstant(), price, price, price, price, 0L);
    }

    private static FundamentalFigure figure(String label, String period, String value, String unit, Kind kind) {
        return new FundamentalFigure(label, period, new BigDecimal(value), unit, kind, null);
    }

    private static FundamentalHistory history(FundamentalFigure... figures) {
        return FundamentalHistory.of(List.of(new SecurityFundamentals("DE0000000001", "", "Beispiel SE", Instant.parse("2026-03-01T10:00:00Z"),
                "Test", "", DataAvailability.AVAILABLE, false, CompanyProfile.empty(), List.of(figures), List.of(), null)));
    }
}
