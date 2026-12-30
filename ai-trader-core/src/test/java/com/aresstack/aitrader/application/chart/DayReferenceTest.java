package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DayReferenceTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final LocalDate FRIDAY = LocalDate.of(2026, 12, 11);
    private static final List<Candle> DAYS = List.of(day("2026-12-09", "98"), day("2026-12-10", "100"), day("2026-12-11", "103"));

    private static Candle day(String date, String close) {
        BigDecimal price = new BigDecimal(close);
        return new Candle(LocalDate.parse(date).atStartOfDay(BERLIN).toInstant(), price, price, price, price, 1L);
    }

    private static Optional<DayReference> friday(List<Candle> days, String stated) {
        return DayReference.of(days, FRIDAY, new BigDecimal("103.2"), stated == null ? null : new BigDecimal(stated), BERLIN);
    }

    @Test void theQuotesOwnFigureStaysWhileItMeansTheDayBefore() {
        assertEquals(new DayReference(new BigDecimal("100.05"), null), friday(DAYS, "100.05").orElseThrow());
    }

    @Test void aQuoteThatHasGoneOverToTheNextDayIsReplaced() {
        assertEquals(new DayReference(new BigDecimal("100"), LocalDate.of(2026, 12, 10)), friday(DAYS, "103").orElseThrow());
        // Without a candle of the day itself its last price tells the same.
        assertEquals(new BigDecimal("100"), friday(DAYS.subList(0, 2), "103").orElseThrow().price());
        assertEquals(new BigDecimal("100"), friday(DAYS, null).orElseThrow().price());
    }

    @Test void withoutADayBeforeTheQuoteIsAllThereIs() {
        assertEquals(new DayReference(new BigDecimal("103"), null), friday(DAYS.subList(2, 3), "103").orElseThrow());
        assertEquals(Optional.empty(), friday(List.of(), null));
    }
}
