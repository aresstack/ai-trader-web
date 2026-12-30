package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GermanMomentTest {
    private static final LocalDate DAY = LocalDate.of(2027, 1, 14);

    private static GermanMoment newYork(LocalDate day, int hour, int minute) {
        return GermanMoment.of(EventTiming.at(day, LocalTime.of(hour, minute), MarketSession.NEW_YORK)).orElseThrow();
    }

    @Test void aDocumentedTimeIsConvertedAndTheLocalOneStaysReadable() {
        GermanMoment inflation = newYork(DAY, 8, 30);
        assertEquals("14:30", inflation.shortText());
        assertEquals("um 14:30 Uhr", inflation.phrase());
        assertEquals("8:30 Uhr in New York", inflation.local());
        assertEquals(DaySlot.BEFORE_OPEN, inflation.slot());

        assertEquals(DaySlot.SESSION, newYork(DAY, 14, 0).slot());
        assertEquals(DaySlot.AFTER_CLOSE, newYork(DAY, 16, 30).slot());
    }

    @Test void lateInNewYorkIsTheNextMorningHere() {
        GermanMoment speech = newYork(DAY, 19, 0);
        assertEquals(DAY.plusDays(1), speech.day());
        assertEquals("1:00", speech.shortText());
        assertEquals(DaySlot.BEFORE_OPEN, speech.slot());
    }

    @Test void aPartOfTheDayBecomesItsBorderInGermanTime() {
        GermanMoment after = GermanMoment.of(EventTiming.us(DAY, MarketPhase.AFTER_CLOSE)).orElseThrow();
        assertEquals("ab 22:00", after.shortText());
        assertEquals("nach Börsenschluss (ab 22:00 Uhr)", after.phrase());
        assertEquals(DaySlot.AFTER_CLOSE, after.slot());
        assertEquals("", after.local());
        GermanMoment before = GermanMoment.of(EventTiming.us(DAY, MarketPhase.BEFORE_OPEN)).orElseThrow();
        assertEquals("vor 15:30", before.shortText());
        assertEquals("vor Börsenbeginn (bis 15:30 Uhr)", before.phrase());
        assertEquals("15:30–22:00", GermanMoment.of(EventTiming.us(DAY, MarketPhase.DURING_SESSION)).orElseThrow().shortText());
    }

    @Test void theHoursMoveWhileOnlyOneCountryHasChangedItsClocks() {
        LocalDate march = LocalDate.of(2027, 3, 16);
        assertEquals(LocalTime.of(14, 30), GermanMoment.open(march));
        assertEquals("ab 21:00", GermanMoment.of(EventTiming.us(march, MarketPhase.AFTER_CLOSE)).orElseThrow().shortText());
        assertEquals(DaySlot.SESSION, newYork(march, 9, 45).slot());
        assertEquals(LocalTime.of(15, 30), GermanMoment.open(LocalDate.of(2027, 4, 1)));
    }

    @Test void afterXetraNewYorkIsStillTrading() {
        GermanMoment report = GermanMoment.of(EventTiming.on(DAY, MarketPhase.AFTER_CLOSE, MarketSession.BERLIN)).orElseThrow();
        assertEquals("ab 17:30", report.shortText());
        assertEquals(DaySlot.SESSION, report.slot());
        assertEquals("vor 9:00", GermanMoment.of(EventTiming.on(DAY, MarketPhase.BEFORE_OPEN, MarketSession.BERLIN)).orElseThrow().shortText());
    }

    @Test void nothingIsInventedWithoutATime() {
        GermanMoment day = GermanMoment.of(EventTiming.on(DAY, MarketPhase.UNKNOWN, MarketSession.BERLIN)).orElseThrow();
        assertEquals(DaySlot.UNTIMED, day.slot());
        assertEquals("", day.shortText());
        assertEquals(DaySlot.UNTIMED, GermanMoment.of(EventTiming.on(DAY, MarketPhase.AFTER_CLOSE, ZoneId.of("Asia/Tokyo"))).orElseThrow().slot());
        assertTrue(GermanMoment.of(EventTiming.undated("Mitte Januar")).isEmpty());
    }
}
