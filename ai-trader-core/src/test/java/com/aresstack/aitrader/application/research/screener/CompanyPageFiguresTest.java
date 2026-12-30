package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.FundamentalFigure.Kind;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An invented company page read as the numbers a screener sorts by. */
class CompanyPageFiguresTest {
    private static FundamentalFigure row(String label, String period, String value, String unit) {
        return new FundamentalFigure(label, period, value == null ? null : new BigDecimal(value), unit, period.endsWith("e") ? Kind.ESTIMATE
                : period.isEmpty() ? Kind.CURRENT : Kind.HISTORICAL, null);
    }

    private static SecurityFundamentals page(Map<String, String> attributes, FundamentalFigure... rows) {
        return new SecurityFundamentals("XX0000000001", "", "Demo AG", Instant.EPOCH, "Testquelle", "", DataAvailability.AVAILABLE, true,
                new CompanyProfile("Demo AG", "", "", "", "", attributes), List.of(rows), List.of(), null);
    }

    @Test void aWholePageBecomesRatiosThatMoveWithThePrice() {
        StockFigures figures = CompanyPageFigures.of(page(Map.of(), row("Marktkapital.", "", "5", "Mrd. EUR"), row("Umsatz", "2029", "1000", "Mio. EUR"),
                row("Umsatz", "2030", "1100", "Mio. EUR"), row("Umsatz", "2031e", "1300", "Mio. EUR"), row("Jahresüberschuss", "2029", "200", "Mio. EUR"),
                row("Jahresüberschuss", "2030", "250", "Mio. EUR"), row("Ergebnis je Aktie", "2030", "2.50", "EUR"),
                row("Dividende je Aktie", "2030", "1.20", "EUR"), row("Eigenkapital", "2030", "1", "Mrd. EUR"))).orElseThrow();
        assertEquals(100e6, figures.shares(), 1);
        assertEquals("EUR", figures.currency());
        assertEquals(LocalDate.of(2030, 12, 31), figures.asOf());
        assertEquals(20, figures.priceEarnings(50), 1e-9);
        assertEquals(6e9, figures.marketCap(60), 1);
        assertEquals(25, figures.netIncomeGrowth(), 1e-9);
        assertEquals(10, figures.revenueGrowth(), 1e-9);
        assertEquals(2.4, figures.dividendYield(50), 1e-9);
        assertEquals("Testquelle", figures.source());
    }

    @Test void theStatedNumberOfSharesCountsFirst() {
        StockFigures figures = CompanyPageFigures.of(page(Map.of("Aktien im Umlauf", "1.250,5 Mio."), row("Ergebnis je Aktie", "2030", "2", "EUR"))).orElseThrow();
        assertEquals(1_250.5e6, figures.shares(), 1);
        assertEquals(2_501e6, figures.netIncome(), 1);
    }

    @Test void whatThePageDoesNotSayStaysUnknown() {
        StockFigures figures = CompanyPageFigures.of(page(Map.of(), row("Marktkapital.", "", "5", "Mrd. EUR"))).orElseThrow();
        assertEquals(5e9, figures.marketCap(123), 1, "the page's own value while the number of shares is unknown");
        assertTrue(Double.isNaN(figures.priceEarnings(10)) && Double.isNaN(figures.dividendYield(10)) && Double.isNaN(figures.netIncomeGrowth()));
        assertTrue(CompanyPageFigures.of(page(Map.of(), row("KGV", "2030", "12", ""))).isEmpty());
        assertTrue(CompanyPageFigures.of(null).isEmpty());
    }
}
