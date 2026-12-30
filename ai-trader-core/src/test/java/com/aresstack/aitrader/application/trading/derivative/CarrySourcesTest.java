package com.aresstack.aitrader.application.trading.derivative;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.derivative.DividendOutlook;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/** Reference rates and dividends as the valuation asks for them; synthetic figures throughout. */
class CarrySourcesTest {
    private static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final String ISIN = "DE000TEST018";
    private static final UnderlyingId UNDERLYING = new UnderlyingId("ISIN:" + ISIN);

    private static NavigableMap<Integer, BigDecimal> curve(String... tenorAndPercent) {
        NavigableMap<Integer, BigDecimal> curve = new TreeMap<>();
        for (int i = 0; i < tenorAndPercent.length; i += 2) curve.put(Integer.parseInt(tenorAndPercent[i]), new BigDecimal(tenorAndPercent[i + 1]));
        return curve;
    }

    private static RateTable table(RateTable.Convention convention) {
        NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> days = new TreeMap<>();
        days.put(LocalDate.of(2026, 2, 27), curve("1", "2.0", "91", "2.2", "365", "3.0"));
        days.put(LocalDate.of(2026, 1, 15), curve("1", "1.0", "365", "1.0"));
        return new RateTable(Map.of("EUR", new RateTable.Series("Test", convention, days)));
    }

    // ── Rates ───────────────────────────────────────────────────

    @Test void interpolatesBetweenTermsAndKeepsTheEndsFlat() {
        RateTable table = table(RateTable.Convention.CONTINUOUS);
        assertEquals(0.022, table.rate("EUR", TODAY, 91).value().doubleValue(), 1e-9);
        assertEquals(0.026, table.rate("eur", TODAY, 228).value().doubleValue(), 1e-6, "half way between 91 and 365 days");
        assertEquals(0.030, table.rate("EUR", TODAY, 2000).value().doubleValue(), 1e-9);
        assertEquals(0.020, table.rate("EUR", TODAY, 0).value().doubleValue(), 1e-9);
    }

    @Test void answersWithTheLatestCurveOnOrBeforeTheAskedDaySoAReplayNeverLooksAhead() {
        RateTable table = table(RateTable.Convention.CONTINUOUS);
        Sourced<BigDecimal> current = table.rate("EUR", TODAY, 365);
        assertEquals(DataQuality.DELAYED, current.quality());
        assertTrue(current.note().contains("2026-02-27"));
        Sourced<BigDecimal> earlier = table.rate("EUR", LocalDate.of(2026, 2, 20), 365);
        assertEquals(0.010, earlier.value().doubleValue(), 1e-9, "the February curve was not published yet");
        assertEquals(DataQuality.STALE, earlier.quality(), "36 days old");
        assertFalse(table.rate("EUR", LocalDate.of(2026, 1, 1), 365).available());
        assertFalse(table.rate("CHF", TODAY, 365).available());
        assertFalse(table.rate(null, TODAY, 365).available());
    }

    @Test void convertsBondEquivalentYieldsToContinuousCompounding() {
        double continuous = table(RateTable.Convention.SEMI_ANNUAL).rate("EUR", TODAY, 365).value().doubleValue();
        assertEquals(2 * Math.log(1.015), continuous, 1e-6);
        assertTrue(continuous < 0.03);
    }

    // ── Dividends ───────────────────────────────────────────────

    private static SecurityFundamentals snapshot(Instant collectedAt, DividendRecord... dividends) {
        return new SecurityFundamentals(ISIN, "TEST01", "Test AG", collectedAt, "Testquelle", "", DataAvailability.AVAILABLE, false, null,
                List.of(), List.of(dividends), null);
    }

    private static EventCalendar calendarWith(LocalDate exDay, String amount, String currency, Instant observedAt) {
        EventCalendar calendar = new EventCalendar(Clock.fixed(observedAt, ZoneOffset.UTC));
        calendar.record(List.of(MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.ofIsin(ISIN), EventTiming.us(exDay, MarketPhase.UNKNOWN),
                EventStatus.CONFIRMED, EventSource.of("Test", observedAt)).withDetails(new EventDetails.Dividend(new BigDecimal(amount), currency))));
        return calendar;
    }

    @Test void exDaysOfTheCalendarComeFirst() {
        EventCalendar calendar = calendarWith(LocalDate.of(2026, 5, 12), "2.50", "EUR", NOW.minusSeconds(3600));
        KnownDividends source = new KnownDividends(isin -> List.of(snapshot(NOW.minusSeconds(60), new DividendRecord("2025", LocalDate.of(2025, 5, 14), new BigDecimal("2.00"), "EUR", null, ""))), () -> calendar);
        DividendOutlook outlook = source.outlook(UNDERLYING, "EUR", TODAY, LocalDate.of(2026, 6, 19), NOW);
        assertEquals(List.of(new DividendOutlook.Payment(LocalDate.of(2026, 5, 12), new BigDecimal("2.50"), false)), outlook.payments());
        assertFalse(outlook.estimated());
        assertEquals("Ereigniskalender", outlook.source());
    }

    @Test void anExDayKnownByExchangeSymbolOnlyIsFoundThroughTheAssignedSymbol() {
        Instant seen = NOW.minusSeconds(3600);
        EventCalendar calendar = new EventCalendar(Clock.fixed(seen, ZoneOffset.UTC));
        calendar.record(List.of(MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.ofSymbol("TST"), EventTiming.us(LocalDate.of(2026, 5, 12), MarketPhase.UNKNOWN),
                EventStatus.CONFIRMED, EventSource.of("Test", seen)).withDetails(new EventDetails.Dividend(new BigDecimal("0.40"), "USD"))));
        LocalDate until = LocalDate.of(2026, 6, 19);
        assertFalse(new KnownDividends(null, () -> calendar).outlook(UNDERLYING, "USD", TODAY, until, NOW).known(), "the ISIN alone does not find it");
        KnownDividends linked = new KnownDividends(null, () -> calendar, isin -> java.util.Optional.of("TST"));
        assertEquals(List.of(new DividendOutlook.Payment(LocalDate.of(2026, 5, 12), new BigDecimal("0.40"), false)),
                linked.outlook(UNDERLYING, "USD", TODAY, until, NOW).payments());
    }

    @Test void anExDayTheSourceOnlyExpectsStaysAnEstimate() {
        Instant seen = NOW.minusSeconds(3600);
        EventCalendar calendar = new EventCalendar(Clock.fixed(seen, ZoneOffset.UTC));
        calendar.record(List.of(MarketEvent.of(EventKind.EX_DIVIDEND, EventSubject.ofIsin(ISIN), EventTiming.us(LocalDate.of(2026, 5, 12), MarketPhase.UNKNOWN),
                EventStatus.ESTIMATED, EventSource.of("Test", seen)).withDetails(new EventDetails.Dividend(new BigDecimal("2.50"), "EUR"))));
        DividendOutlook outlook = new KnownDividends(null, () -> calendar).outlook(UNDERLYING, "EUR", TODAY, LocalDate.of(2026, 6, 19), NOW);
        assertTrue(outlook.known());
        assertTrue(outlook.estimated());
        assertEquals(DataQuality.MODEL, outlook.quality());
    }

    @Test void anExDayOutsideThePeriodOrInAnotherCurrencyOrLearnedLaterDoesNotCount() {
        LocalDate until = LocalDate.of(2026, 6, 19);
        KnownDividends late = new KnownDividends(null, () -> calendarWith(LocalDate.of(2026, 7, 1), "2.50", "EUR", NOW.minusSeconds(3600)));
        assertFalse(late.outlook(UNDERLYING, "EUR", TODAY, until, NOW).known());
        KnownDividends dollars = new KnownDividends(null, () -> calendarWith(LocalDate.of(2026, 5, 12), "2.50", "USD", NOW.minusSeconds(3600)));
        assertFalse(dollars.outlook(UNDERLYING, "EUR", TODAY, until, NOW).known());
        KnownDividends hindsight = new KnownDividends(null, () -> calendarWith(LocalDate.of(2026, 5, 12), "2.50", "EUR", NOW.plusSeconds(86_400)));
        assertFalse(hindsight.outlook(UNDERLYING, "EUR", TODAY, until, NOW).known(), "the replay moment lies before the calendar learned the day");
    }

    /** On the valuation day one euro is 1.25 dollars or 0.80 pounds. */
    private static CurrencyRates rates() {
        return new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", List.of(TODAY),
                Map.of("USD", new double[]{1.25}, "GBP", new double[]{0.8}))), Clock.fixed(NOW, ZoneOffset.UTC), Runnable::run);
    }

    @Test void aDividendInAnotherCurrencyIsConvertedIntoTheOneOfThePrice() {
        LocalDate until = LocalDate.of(2026, 6, 19), exDay = LocalDate.of(2026, 5, 12);
        KnownDividends dollars = new KnownDividends(null, () -> calendarWith(exDay, "2.50", "USD", NOW.minusSeconds(3600)), null, rates());
        DividendOutlook outlook = dollars.outlook(UNDERLYING, "EUR", TODAY, until, NOW);
        assertEquals(List.of(new DividendOutlook.Payment(exDay, new BigDecimal("2"), false)), outlook.payments());
        assertTrue(outlook.note().endsWith("Umgerechnet mit 1 EUR = 1,2500 USD (Referenzkurs der EZB vom "
                + java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy").format(TODAY) + ")."), outlook.note());

        // London quotes in pence what the company pays in pounds; that needs no rate.
        KnownDividends pounds = new KnownDividends(null, () -> calendarWith(exDay, "0.30", "GBP", NOW.minusSeconds(3600)));
        assertEquals(List.of(new DividendOutlook.Payment(exDay, new BigDecimal("30"), false)), pounds.outlook(UNDERLYING, "GBX", TODAY, until, NOW).payments());

        KnownDividends company = new KnownDividends(isin -> List.of(snapshot(NOW.minusSeconds(60),
                new DividendRecord("2025", LocalDate.of(2025, 5, 14), new BigDecimal("1.00"), "USD", null, ""))), null, null, rates());
        assertEquals(List.of(new DividendOutlook.Payment(LocalDate.of(2026, 5, 14), new BigDecimal("0.8"), true)),
                company.outlook(UNDERLYING, "EUR", TODAY, until, NOW).payments());
    }

    @Test void withoutARateTheYieldStillCountsAndNothingIsGuessed() {
        LocalDate until = LocalDate.of(2026, 6, 19);
        KnownDividends yielding = new KnownDividends(isin -> List.of(snapshot(NOW.minusSeconds(60),
                new DividendRecord("2025", LocalDate.of(2025, 5, 14), new BigDecimal("1.00"), "CHF", new BigDecimal("3.1"), ""))), null, null, rates());
        assertEquals(0, new BigDecimal("0.031").compareTo(yielding.outlook(UNDERLYING, "EUR", TODAY, until, NOW).yield()));
        KnownDividends amountOnly = new KnownDividends(isin -> List.of(snapshot(NOW.minusSeconds(60),
                new DividendRecord("2025", LocalDate.of(2025, 5, 14), new BigDecimal("1.00"), "CHF", null, ""))), null, null, rates());
        DividendOutlook unknown = amountOnly.outlook(UNDERLYING, "EUR", TODAY, until, NOW);
        assertFalse(unknown.known());
        assertTrue(unknown.note().startsWith("Dividenden nur in anderer Währung als der Basiswertkurs. "), unknown.note());
    }

    @Test void withoutCalendarTheLatestDatedDividendIsMovedForwardByWholeYearsAndMarkedAsEstimate() {
        KnownDividends source = new KnownDividends(isin -> List.of(snapshot(NOW.minusSeconds(60),
                new DividendRecord("2024", LocalDate.of(2024, 5, 15), new BigDecimal("1.80"), "EUR", null, ""),
                new DividendRecord("2025", LocalDate.of(2025, 5, 14), new BigDecimal("2.00"), "EUR", null, ""))), null);
        DividendOutlook oneYear = source.outlook(UNDERLYING, "EUR", TODAY, LocalDate.of(2026, 6, 19), NOW);
        assertEquals(List.of(new DividendOutlook.Payment(LocalDate.of(2026, 5, 14), new BigDecimal("2.00"), true)), oneYear.payments());
        assertTrue(oneYear.estimated());
        assertEquals(DataQuality.MODEL, oneYear.quality());
        assertEquals(2, source.outlook(UNDERLYING, "EUR", TODAY, LocalDate.of(2027, 6, 18), NOW).payments().size());
        DividendOutlook before = source.outlook(UNDERLYING, "EUR", TODAY, LocalDate.of(2026, 4, 17), NOW);
        assertTrue(before.known(), "known that nothing is due before the ex-day");
        assertTrue(before.payments().isEmpty());
        assertNull(before.yield());
    }

    @Test void withoutAnyDayTheStatedYieldOfTheLatestYearIsUsed() {
        KnownDividends source = new KnownDividends(isin -> List.of(snapshot(NOW.minusSeconds(60),
                new DividendRecord("2024", null, new BigDecimal("1.80"), "EUR", new BigDecimal("2.4"), ""),
                new DividendRecord("2025", null, new BigDecimal("2.00"), "EUR", new BigDecimal("3.1"), ""))), null);
        DividendOutlook outlook = source.outlook(UNDERLYING, "EUR", TODAY, LocalDate.of(2026, 6, 19), NOW);
        assertEquals(0, new BigDecimal("0.031").compareTo(outlook.yield()));
        assertTrue(outlook.payments().isEmpty());
        assertTrue(outlook.estimated());
    }

    @Test void unknownStaysUnknown() {
        LocalDate until = LocalDate.of(2026, 6, 19);
        assertFalse(new KnownDividends(null, null).outlook(UNDERLYING, "EUR", TODAY, until, NOW).known());
        assertFalse(new KnownDividends(null, null).outlook(new UnderlyingId("WKN:TEST01"), "EUR", TODAY, until, NOW).known());
        KnownDividends later = new KnownDividends(isin -> List.of(snapshot(NOW.plusSeconds(60),
                new DividendRecord("2025", LocalDate.of(2025, 5, 14), new BigDecimal("2.00"), "EUR", null, ""))), null);
        assertFalse(later.outlook(UNDERLYING, "EUR", TODAY, until, NOW).known(), "collected after the valuation moment");
        KnownDividends failing = new KnownDividends(isin -> { throw new IllegalStateException("store"); }, () -> { throw new IllegalStateException("calendar"); });
        assertFalse(failing.outlook(UNDERLYING, "EUR", TODAY, until, NOW).known());
    }
}
