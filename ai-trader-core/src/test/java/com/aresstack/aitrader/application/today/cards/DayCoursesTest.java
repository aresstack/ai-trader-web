package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.today.TodayLine.Course;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import static com.aresstack.aitrader.application.today.cards.TodayMarket.berlin;
import static com.aresstack.aitrader.application.today.cards.TodayMarket.candle;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DayCoursesTest {
    private static final Duration STEP = Duration.ofMinutes(15);

    @Test
    void theLineFillsOnlyThePartOfTheDayThatIsOver() {
        List<Candle> candles = List.of(candle(berlin("2026-03-03T17:15:00"), 99, 100), candle(berlin("2026-03-04T09:00:00"), 100, 101),
                candle(berlin("2026-03-04T09:15:00"), 101, 102));
        Course course = DayCourses.day(candles, STEP, TodayMoment.xetra(), new BigDecimal("102.5"), berlin("2026-03-04T13:15:00"), new BigDecimal("100"), berlin("2026-03-04T13:15:00"));
        assertEquals(0.0, course.places().get(0));
        // Xetra trades 510 minutes; 255 of them are over.
        assertEquals(0.5, course.places().get(course.places().size() - 1), 1e-9);
        assertEquals(102.5, course.values().get(course.values().size() - 1));
        assertEquals(100, course.reference());
    }

    @Test
    void beforeTheOpeningTheLastDayIsShownInFull() {
        List<Candle> candles = List.of(candle(berlin("2026-03-02T17:15:00"), 97, 98), candle(berlin("2026-03-03T09:00:00"), 99, 99), candle(berlin("2026-03-03T17:15:00"), 99, 100));
        Course course = DayCourses.day(candles, STEP, TodayMoment.xetra(), new BigDecimal("100"), berlin("2026-03-03T17:36:00"), null, berlin("2026-03-04T08:00:00"));
        assertEquals(1.0, course.places().get(course.places().size() - 1));
        assertEquals(98, course.reference());
        assertEquals((100.0 / 98 - 1) * 100, DayCourses.change(course).orElseThrow(), 1e-9);
    }

    @Test
    void whatIsTradedAroundTheClockShowsTheLastTwentyFourHours() {
        List<Candle> candles = List.of(candle(berlin("2026-03-03T09:00:00"), 1.10, 1.10), candle(berlin("2026-03-03T16:00:00"), 1.10, 1.11), candle(berlin("2026-03-04T09:45:00"), 1.11, 1.12));
        Course course = DayCourses.day(candles, STEP, null, null, null, null, berlin("2026-03-04T10:00:00"));
        assertEquals(1.10, course.reference());
        assertEquals(1.12, course.values().get(course.values().size() - 1));
    }

    @Test
    void withoutCandlesThereIsNoLine() {
        assertNull(DayCourses.day(List.of(), STEP, TodayMoment.xetra(), BigDecimal.TEN, berlin("2026-03-04T10:00:00"), BigDecimal.TEN, berlin("2026-03-04T10:00:00")));
    }

    @Test
    void aWeekGoesFromTheCloseBeforeItToTheLastPrice() {
        TodayMarket market = new TodayMarket("2026-03-07T11:00:00");
        market.add("XX000000DE01", "Demo Alpha AG", "EUR");
        market.closes("XX000000DE01", LocalDate.of(2026, 3, 6), 95, 100, 101, 103, 102, 104, 106);
        DayCourses.Week week = market.courses().week(market.listings.get("XX000000DE01"), null).orElseThrow();
        assertEquals(6, week.change(), 1e-9);
        assertEquals(LocalDate.of(2026, 2, 27), week.from());
        assertEquals(List.of(0.0, 0.2, 0.4, 0.6, 0.8, 1.0), week.course().places());
        assertTrue(market.courses().week(market.add("XX000000DE02", "Demo Beta AG", "EUR"), null).isEmpty());
    }
}
