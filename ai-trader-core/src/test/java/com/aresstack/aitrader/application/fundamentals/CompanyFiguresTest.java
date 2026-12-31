package com.aresstack.aitrader.application.fundamentals;

import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.FundamentalFigure.Kind;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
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
        assertFigure(CompanyFigure.SHARES, "Stücke");
        assertEquals(Optional.empty(), CompanyFigure.of("Umsatzrendite"));
        assertEquals(Optional.empty(), CompanyFigure.of(null));
    }

    /** What a German broker's balance page and its forecast call their rows. */
    @Test void everyRowOfABalancePageIsExplained() {
        assertFigure(CompanyFigure.PRETAX_INCOME, "Ergebnis der gew. Geschäftstätigkeit");
        assertFigure(CompanyFigure.HOLDINGS_RESULT, "Beteiligungsergebnis");
        assertFigure(CompanyFigure.INTEREST_RESULT, "Zinsergebnis");
        assertFigure(CompanyFigure.EPS, "Ergebnisse je Aktie netto", "Gewinn je Aktie");
        assertFigure(CompanyFigure.EPS_PRETAX, "Ergebnisse je Aktie brutto");
        assertFigure(CompanyFigure.PAYOUT, "Ausschüttungssumme");
        assertFigure(CompanyFigure.DIVIDEND, "Dividende Stammaktien");
        assertFigure(CompanyFigure.PREFERRED_DIVIDEND, "Dividende Vorzugsaktien");
        assertFigure(CompanyFigure.SPECIAL_DIVIDEND, "Sonderdividende");
        assertFigure(CompanyFigure.DEPRECIATION, "Abschreibungen auf Anlagevermögen");
        assertFigure(CompanyFigure.EMPLOYEES, "Mitarbeiter (Anzahl)");
        assertFigure(CompanyFigure.CASH, "liquide Mittel");
        assertFigure(CompanyFigure.EQUITY, "Eigenkapital (wirtschaftliches)");
        assertFigure(CompanyFigure.SHARE_CAPITAL, "Gezeichnetes Kapital");
        assertFigure(CompanyFigure.LIABILITIES, "Verbindlichkeiten");
        assertFigure(CompanyFigure.BANK_DEBT, "Verbindlichkeiten gegenüber Kreditinstituten");
        assertFigure(CompanyFigure.PRETAX_MARGIN, "Bruttorendite");
        assertFigure(CompanyFigure.NET_MARGIN, "Nettorendite", "Nettomarge");
        assertFigure(CompanyFigure.EBITDA, "EbitDa", "EBITDA");
        assertFigure(CompanyFigure.PCF, "KCV");
        assertFigure(CompanyFigure.CASH_FLOW_PER_SHARE, "Cashflow je Aktie");
        assertFigure(CompanyFigure.NET_DEBT, "Nettoverschuldung");
        assertFigure(CompanyFigure.GROWTH, "Gewinnwachstum");
    }

    @Test void theProfitBeforeTaxIsNotTakenForTheProfit() {
        CompanyFigures figures = figures(figure("Ergebnisse je Aktie brutto", "2024", "6", "EUR", Kind.HISTORICAL), figure("Ergebnisse je Aktie brutto", "2025", "7", "EUR", Kind.HISTORICAL),
                figure("Ergebnisse je Aktie netto", "2024", "4", "EUR", Kind.HISTORICAL), figure("Ergebnisse je Aktie netto", "2025", "5", "EUR", Kind.HISTORICAL));
        assertEquals(5, figures.newest(CompanyFigure.EPS).orElseThrow().value().intValue());
    }

    @Test void everyFigureIsExplained() {
        for (CompanyFigure figure : CompanyFigure.values()) {
            assertFalse(figure.explanation().isBlank());
            assertEquals(Optional.of(figure), CompanyFigure.of(figure.label()), "the usual name finds the figure itself");
            assertEquals(List.of(figure), Arrays.stream(CompanyFigure.values()).filter(other -> other.matches(figure.label())).toList(), "and no other one");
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

    @Test void whatACompanyOwnsIsReadFromItsLastQuarter() {
        FundamentalFigure year = figure("Eigenkapital", "2025", "50", "Mio. EUR", Kind.HISTORICAL);
        CompanyFigures figures = figures(year, figure("Eigenkapital", "Q3 2026", "60", "Mio. EUR", Kind.HISTORICAL), figure("Eigenkapital", "Q4 2025", "50", "Mio. EUR", Kind.HISTORICAL));
        assertEquals(60_000_000, figures.newest(CompanyFigure.EQUITY).orElseThrow().value().intValue());
        assertEquals(2025, figures.lastReported(CompanyFigure.EQUITY).orElseThrow().year(), "the years themselves stay as they are");
        CompanyFigures annual = figures(figure("Eigenkapital", "Q3 2024", "40", "Mio. EUR", Kind.HISTORICAL), year);
        assertEquals(2025, annual.newest(CompanyFigure.EQUITY).orElseThrow().year(), "a company that no longer reports quarters");
    }

    @Test void whatIsMuchOlderThanTheLastResultsIsNotTheNewest() {
        FundamentalFigure profit = figure("Jahresüberschuss", "2025", "9", "Mio. EUR", Kind.HISTORICAL);
        CompanyFigures figures = figures(profit, figure("Dividende je Aktie", "2021", "2", "EUR", Kind.HISTORICAL), figure("Dividende je Aktie", "2023", "1", "EUR", Kind.HISTORICAL));
        assertEquals(Optional.empty(), figures.newest(CompanyFigure.DIVIDEND));
        assertEquals(2023, figures.lastReported(CompanyFigure.DIVIDEND).orElseThrow().year(), "the year itself stays known");
        assertEquals(2024, figures(profit, figure("Dividende je Aktie", "2024", "1", "EUR", Kind.HISTORICAL)).newest(CompanyFigure.DIVIDEND).orElseThrow().year());
    }

    @Test void onlyACompanyWithoutAWholeYearIsReadByItsQuarters() {
        FundamentalFigure[] quarters = {figure("Umsatz", "Q3 2026", "15", "Mio. USD", Kind.HISTORICAL), figure("Umsatz", "Q2 2026", "9", "Mio. USD", Kind.HISTORICAL),
                figure("Umsatz", "Q3 2025", "10", "Mio. USD", Kind.HISTORICAL), figure("Jahresüberschuss", "Q2 2026", "3", "Mio. USD", Kind.HISTORICAL),
                figure("Umsatz", "2026e", "60", "Mio. USD", Kind.ESTIMATE), figure("Eigenkapital", "2025", "40", "Mio. USD", Kind.HISTORICAL)};
        CompanyFigures young = figures(quarters);
        CompanyFigures.Quarter last = young.lastQuarter().orElseThrow();
        assertEquals("Q3", last.name());
        assertEquals(List.of(2025, 2026), last.figures().reported(CompanyFigure.REVENUE).stream().map(CompanyFigures.Year::year).toList());
        assertEquals(15_000_000, last.figures().lastReported(CompanyFigure.REVENUE).orElseThrow().value().intValue());
        assertTrue(last.figures().reported(CompanyFigure.NET_INCOME).isEmpty(), "the profit of the quarter before is not that of this one");
        assertTrue(young.reported(CompanyFigure.REVENUE).isEmpty(), "a quarter is never taken for a year");
        assertTrue(CompanyFigures.none().lastQuarter().isEmpty());

        FundamentalFigure[] grown = Arrays.copyOf(quarters, quarters.length + 2);
        grown[quarters.length] = figure("Umsatz", "2024", "30", "Mio. EUR", Kind.HISTORICAL);
        grown[quarters.length + 1] = figure("Umsatz", "2025", "38", "Mio. USD", Kind.HISTORICAL);
        assertTrue(figures(grown).lastQuarter().isEmpty(), "whole years in two currencies are whole years");
        assertTrue(figures(grown).quarters().isEmpty());
        CompanyFigures.Quarter lately = figures(grown).lately().orElseThrow();
        assertEquals("Q3", lately.name(), "how it went since is known all the same");
        assertEquals(List.of(2025, 2026), lately.figures().reported(CompanyFigure.REVENUE).stream().map(CompanyFigures.Year::year).toList());
        assertFalse(figures(grown).everyQuarter().isEmpty());
        assertEquals(4 * 2026 + 3, figures(grown).newestSinceTheYear());
        assertEquals(CompanyFigures.NOW, figures(figure("Umsatz", "2025", "38", "Mio. USD", Kind.HISTORICAL), quarters[0], figure("Umsatz", "letzte 12 Monate", "50", "Mio. USD", Kind.CURRENT))
                .running("Umsatz").orElseThrow().year());
        FundamentalFigure[] later = {figure("Umsatz", "2026", "61", "Mio. USD", Kind.HISTORICAL), quarters[0], quarters[2]};
        assertTrue(figures(later).lately().isEmpty(), "the whole year has been reported since");
        assertEquals(0, figures(later).newestSinceTheYear());
        assertTrue(figures(later).running("Umsatz").isEmpty());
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
