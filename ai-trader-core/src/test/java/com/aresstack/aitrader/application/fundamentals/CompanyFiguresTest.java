package com.aresstack.aitrader.application.fundamentals;

import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.FundamentalFigure.Kind;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class CompanyFiguresTest {
    @Test void everyRowNameOfTheProvidersFindsItsFigure() {
        assertFigure(CompanyFigure.REVENUE, "Umsatz", "Umsatz in Mio.");
        assertFigure(CompanyFigure.NET_INCOME, "Jahresüberschuss", "Konzernergebnis");
        assertFigure(CompanyFigure.EPS, "Ergebnis je Aktie", "Gewinn je Aktie (verwässert)");
        assertFigure(CompanyFigure.DIVIDEND, "Dividende je Aktie");
        assertFigure(CompanyFigure.DIVIDEND_YIELD, "Dividendenrendite");
        assertFigure(CompanyFigure.PE, "KGV");
        assertFigure(CompanyFigure.EQUITY_RATIO, "Eigenkapitalquote");
        assertFigure(CompanyFigure.EQUITY, "Eigenkapital");
        assertFigure(CompanyFigure.OPERATING_INCOME, "Operatives Ergebnis", "EBIT");
        assertFigure(CompanyFigure.CASH_FLOW, "Operativer Cashflow");
        assertFigure(CompanyFigure.FREE_CASH_FLOW, "Freier Cashflow");
        assertFigure(CompanyFigure.SHARES, "Aktien im Umlauf");
        assertEquals(Optional.empty(), CompanyFigure.of("Umsatzrendite"));
        assertEquals(Optional.empty(), CompanyFigure.of("Cashflow je Aktie"));
        assertEquals(Optional.empty(), CompanyFigure.of(null));
    }

    @Test void everyFigureIsExplained() {
        for (CompanyFigure figure : CompanyFigure.values()) {
            assertFalse(figure.explanation().isBlank());
            assertEquals(Optional.of(figure), CompanyFigure.of(figure.label()), "the usual name finds the figure itself");
        }
    }

    private static void assertFigure(CompanyFigure figure, String... labels) {
        for (String label : labels) assertEquals(Optional.of(figure), CompanyFigure.of(label), label);
    }

    @Test void theLastFourQuartersBeatTheLastWholeYear() {
        CompanyFigures figures = figures(figure("Umsatz", "2024", "10", "Mrd. USD", Kind.HISTORICAL), figure("Umsatz", "2025", "12", "Mrd. USD", Kind.HISTORICAL),
                figure("Umsatz", "2026e", "15", "Mrd. USD", Kind.ESTIMATE), figure("Umsatz", "Q3 2026", "4", "Mrd. USD", Kind.CURRENT),
                figure("Umsatz", "letzte 12 Monate", "13", "Mrd. USD", Kind.CURRENT));
        assertEquals(List.of(2024, 2025), figures.reported(CompanyFigure.REVENUE).stream().map(CompanyFigures.Year::year).toList());
        assertEquals(List.of(2026), figures.estimated(CompanyFigure.REVENUE).stream().map(CompanyFigures.Year::year).toList());
        CompanyFigures.Year newest = figures.newest(CompanyFigure.REVENUE).orElseThrow();
        assertEquals(0, newest.year());
        assertEquals(0, new BigDecimal("13000000000").compareTo(newest.value()));
        assertEquals("USD", newest.unit());
        assertEquals(2025, figures.lastReported(CompanyFigure.REVENUE).orElseThrow().year());
    }

    @Test void aSingleQuarterIsNeverTakenForAYear() {
        CompanyFigures figures = figures(figure("Ergebnis je Aktie", "2025", "4", "USD", Kind.HISTORICAL), figure("Ergebnis je Aktie", "Q3 2026", "1", "USD", Kind.CURRENT));
        assertEquals(2025, figures.newest(CompanyFigure.EPS).orElseThrow().year());
    }

    @Test void debtAndEquityRatioFollowFromTheBalanceSheet() {
        CompanyFigures figures = figures(figure("Bilanzsumme", "2025", "200", "Mio. EUR", Kind.HISTORICAL), figure("Eigenkapital", "2025", "50", "Mio. EUR", Kind.HISTORICAL));
        assertEquals(0, new BigDecimal("150000000").compareTo(figures.debt().getFirst().value()));
        assertEquals(25, figures.equityRatio().getFirst().value().doubleValue());
        assertTrue(CompanyFigures.none().isEmpty());
        assertTrue(CompanyFigures.none().debt().isEmpty());
    }

    @Test void currenciesAreReadFromTheUnit() {
        assertEquals("EUR", CompanyFigures.currency("Mio. EUR"));
        assertEquals("USD", CompanyFigures.currency("$"));
        assertEquals("", CompanyFigures.currency("%"));
        assertEquals("", CompanyFigures.currency("Mio."));
    }

    private static FundamentalFigure figure(String label, String period, String value, String unit, Kind kind) {
        return new FundamentalFigure(label, period, new BigDecimal(value), unit, kind, null);
    }

    private static CompanyFigures figures(FundamentalFigure... figures) {
        return CompanyFigures.of(List.of(new SecurityFundamentals("XX0000000017", "", "Demo", Instant.parse("2026-03-01T10:00:00Z"), "Demo", "",
                DataAvailability.AVAILABLE, false, null, List.of(figures), List.of(), null)));
    }
}
