package com.aresstack.aitrader.application.today;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TodayTextTest {
    @Test
    void figuresAreGermanAndCarryARealMinus() {
        assertEquals("+1,23 %", TodayText.percent(1.234));
        assertEquals("−0,40 %", TodayText.percent(-0.4));
        assertEquals("0,00 %", TodayText.percent(-0.001));
        assertEquals("24.310,55", TodayText.number(24310.553, 2));
        assertEquals("0,0875 €", TodayText.price(new BigDecimal("0.0875"), "EUR"));
        assertEquals("52,30 $", TodayText.price(new BigDecimal("52.3"), "USD"));
        assertEquals("24.310,00", TodayText.price(new BigDecimal("24310"), "PKT"));
        assertEquals("−123,40 €", TodayText.gain(-123.4, "EUR"));
    }

    @Test
    void daysAreSaidTheWayOneSaysThem() {
        LocalDate wednesday = LocalDate.of(2026, 3, 4);
        assertEquals("morgen", TodayText.ahead(wednesday.plusDays(1), wednesday));
        assertEquals("am Montag", TodayText.ahead(wednesday.plusDays(5), wednesday));
        assertEquals("am 20. März", TodayText.ahead(wednesday.plusDays(16), wednesday));
        assertEquals("gestern", TodayText.ago(wednesday.minusDays(1), wednesday));
        assertEquals("gestern, 21:43 Uhr", TodayText.moment(DayPhaseTest.berlin("2026-03-03T21:43:00"), wednesday));
        assertEquals("9:05 Uhr", TodayText.moment(DayPhaseTest.berlin("2026-03-04T09:05:00"), wednesday));
        assertEquals("Freitag, 21:43 Uhr", TodayText.moment(DayPhaseTest.berlin("2026-02-27T21:43:00"), wednesday));
    }

    @Test
    void whatOnlyACertificateSaysIsLeftOutOfAName() {
        assertEquals("Demo Industrie AG", TodayText.name("Demo Industrie AG Namens-Aktien o.N."));
        assertEquals("Demo Industrie AG", TodayText.name("Demo Industrie AG NA O.N."));
        assertEquals("DEMO CHIP CORP.", TodayText.name("DEMO CHIP CORP. DL-,001"));
        assertEquals("Demo Chip Corp.", TodayText.name("Demo Chip Corp. Registered Shares DL -,001"));
        assertEquals("Demo Auto AG", TodayText.name("Demo Auto AG Inhaber-Vorzugsaktien o.St.o.N"));
        assertEquals("Demo Bank SE", TodayText.name("Demo Bank SE"));
        // A name that consists of nothing else stays.
        assertEquals("NA", TodayText.name("NA"));
    }
}
