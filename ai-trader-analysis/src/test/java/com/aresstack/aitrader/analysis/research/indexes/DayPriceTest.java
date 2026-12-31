package com.aresstack.aitrader.analysis.research.indexes;

import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The change of the day by the rule of docs/domain/boersentage.md; all prices are invented. */
class DayPriceTest {
    private static final Listing LISTING = new Listing(new ListingId("l-1"), "i-1", "DEMO", "Demo-Börse", "EUR", BigDecimal.ONE);
    private static final LocalDate MONDAY = LocalDate.parse("2026-12-28"), TUESDAY = MONDAY.plusDays(1), WEDNESDAY = MONDAY.plusDays(2);
    private static final Instant NOON = Instant.parse("2026-12-30T11:00:00Z");

    @Test
    void aRunningPriceIsMeasuredAgainstTheCloseOfTheDayBefore() {
        DayPrice price = DayPrice.of(quote("103", "102"), WEDNESDAY, stored("2026-12-30T10:40:00Z", "100", "102", "102.5"));

        assertEquals(103, price.price());
        assertEquals(0.98, price.change(), 0.01);
        assertEquals(WEDNESDAY, price.day());
        assertEquals(NOON, price.at());
    }

    @Test
    void afterTheEndOfTheDayTheBrokersPreviousCloseIsTheOneOfThatVeryDay() {
        // The close was 103, the quote calls just that the previous close; the day before ended at 102.
        DayPrice price = DayPrice.of(quote("103", "103"), WEDNESDAY, stored("2026-12-30T21:40:00Z", "100", "102", "103"));

        assertEquals(0.98, price.change(), 0.01);
    }

    @Test
    void withoutTheDaysBeforeNothingIsSaidThatWouldBeWrong() {
        assertTrue(Double.isNaN(DayPrice.of(quote("103", "103"), WEDNESDAY, null).change()), "Whether it did not move or the figure went over, nobody can tell.");
        assertEquals(0.98, DayPrice.of(quote("103", "102"), WEDNESDAY, null).change(), 0.01);
        assertTrue(Double.isNaN(DayPrice.of(quote("103", null), WEDNESDAY, null).change()));
    }

    @Test
    void daysThatWereReadTooLongAgoDoNotCount() {
        // Stored on Monday: Tuesday is missing, and against Monday's close the change would be that of two days.
        DayPrice price = DayPrice.of(quote("103", "102"), WEDNESDAY, stored("2026-12-28T21:00:00Z", "100"));
        assertEquals(0.98, price.change(), 0.01);
    }

    @Test
    void theStoredDaysStandUntilAQuoteTellsMore() {
        StockFacts stored = stored("2026-12-30T21:40:00Z", "100", "102", "103");
        assertEquals(new DayPrice(103, (103.0 / 102 - 1) * 100, WEDNESDAY, null), DayPrice.of(null, null, stored));
        assertEquals(103, DayPrice.of(quote("99", "98"), TUESDAY, stored).price(), "A quote of the day before is older than what is stored.");
        assertEquals(DayPrice.NONE, DayPrice.of(null, null, null));
        assertFalse(DayPrice.NONE.known());
        assertNull(DayPrice.NONE.day());
    }

    /** Closes from Monday on. */
    private static StockFacts stored(String readAt, String... closes) {
        List<DailyBar> bars = new java.util.ArrayList<>();
        for (int i = 0; i < closes.length; i++) {
            BigDecimal close = new BigDecimal(closes[i]);
            bars.add(new DailyBar(MONDAY.plusDays(i), close, close, close, close, BigDecimal.TEN));
        }
        return new StockFacts("XX0000000001", "Demo", new DailySeries("XX0000000001", "i-1", "", "Demo", "", LISTING, true, MONDAY, bars, Instant.parse(readAt)), null, null);
    }

    private static MarketDataSnapshot quote(String last, String previous) {
        return new MarketDataSnapshot(LISTING, "live", Optional.of(new Quote(new BigDecimal(last), BigDecimal.ONE, NOON)), Optional.empty(), Optional.empty(),
                Optional.ofNullable(previous).map(BigDecimal::new), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NOON);
    }
}
