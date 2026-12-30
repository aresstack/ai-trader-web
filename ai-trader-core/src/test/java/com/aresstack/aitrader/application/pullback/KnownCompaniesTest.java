package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.pullback.PullbackFacts;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class KnownCompaniesTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-16T12:00:00Z"), ZoneId.of("UTC"));
    private static final LocalDate YEAR_END = LocalDate.of(2025, 12, 31);
    private static final PullbackStock STOCK = new PullbackStock("USDEMO000017", "Halden Micro", new Instrument("ID", "Halden Micro", "Demo NYSE", "USD", "USDEMO000017", "", BigDecimal.ONE, List.of()),
            new Listing(new ListingId("L"), "ID", "NYSE", "Demo NYSE", "USD", BigDecimal.ONE), "Halbleiter", "us");

    private static KnownCompanies companies(Function<String, Optional<StockFigures>> figures) {
        return new KnownCompanies(() -> null, () -> null, () -> null, figures, CurrencyRates.none(), CLOCK);
    }

    /** A dividend of a share that is quoted in dollars. */
    private static PullbackCompanies.ExDividend dividend(String amount, String currency, CurrencyRates rates) {
        EventCalendar calendar = new EventCalendar(CLOCK);
        calendar.record(List.of(MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.ofIsin(STOCK.isin()), EventTiming.us(LocalDate.of(2026, 3, 11), MarketPhase.UNKNOWN),
                EventStatus.CONFIRMED, EventSource.of("Test", CLOCK.instant())).withDetails(new EventDetails.Dividend(new BigDecimal(amount), currency))));
        List<PullbackCompanies.ExDividend> found = new KnownCompanies(() -> calendar, () -> null, () -> null, isin -> Optional.empty(), rates, CLOCK)
                .dividends(STOCK, LocalDate.of(2026, 3, 9), LocalDate.of(2026, 3, 13));
        assertEquals(1, found.size());
        return found.get(0);
    }

    private static StockFigures figures(double profit, double growth) {
        return new StockFigures("USDEMO000017", "USD", YEAR_END, 100e6, Double.NaN, profit, 900e6, growth, 4, 0, 500e6, "Demo-Daten");
    }

    @Test
    void whatIsMissingStaysEmpty() {
        PullbackCompanies nothing = companies(isin -> Optional.empty());
        assertEquals(PullbackFacts.NONE, nothing.facts(STOCK, true));
        assertEquals(List.of(), nothing.dividends(STOCK, YEAR_END, YEAR_END.plusDays(90)));
        assertNull(companies(isin -> Optional.of(figures(Double.NaN, 12))).facts(STOCK, false).business(), "without a profit there is nothing to say");
    }

    @Test
    void aDividendIsToldInTheCurrencyOfTheShareAtTheRateOfItsDay() {
        CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB",
                List.of(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 11), LocalDate.of(2026, 3, 16)), Map.of("USD", new double[] {1.10, 1.25, 1.40}))), CLOCK, Runnable::run);
        PullbackCompanies.ExDividend converted = dividend("0.80", "EUR", rates);
        assertEquals(1.0, converted.amount(), 1e-12);
        assertEquals("USD", converted.currency());
        assertEquals(LocalDate.of(2026, 3, 11), converted.day());
        assertEquals(0.8, dividend("0.80", "USD", rates).amount(), 1e-12);
        PullbackCompanies.ExDividend stated = dividend("0.80", "EUR", CurrencyRates.none());
        assertEquals(0.8, stated.amount(), 1e-12);
        assertEquals("EUR", stated.currency(), "without a rate it stays as it was stated");
    }

    @Test
    void profitAndItsGrowthComeFromTheFigures() {
        PullbackFacts.Business business = companies(isin -> Optional.of(figures(-40e6, Double.NaN))).facts(STOCK, false).business();
        assertEquals(-40e6, business.profit());
        assertNull(business.growth(), "unknown is not zero");
        assertEquals(YEAR_END, business.until());
        assertEquals("Demo-Daten", business.source());
        assertEquals(18.0, companies(isin -> Optional.of(figures(70e6, 18))).facts(STOCK, false).business().growth());
    }
}
