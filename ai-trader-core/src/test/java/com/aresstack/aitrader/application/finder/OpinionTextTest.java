package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.finder.Opinion.Level;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OpinionTextTest {
    private static final LocalDate TODAY = LocalDate.parse("2026-12-30");

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"212|212", "212,50 $|212.50", "1.212,50 €|1212.50", "24.300|24300", "212 $ (+10 %)|212", " 96.5 |96.5"})
    void readsAPrice(String typed, String price) {
        assertEquals(Level.at(new BigDecimal(price)), OpinionText.level(typed, 1, "Das Kursziel"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"+10 %|10", "10%|10", "-5 %|-5", "−5|-5", "+7,5|7.5"})
    void readsADistance(String typed, String percent) {
        assertEquals(Level.away(new BigDecimal(percent)), OpinionText.level(typed, 1, "Das Kursziel"));
    }

    @Test
    void aDistanceWithoutSignGoesWhereTheShareGoes() {
        assertEquals(Level.away(new BigDecimal("-10")), OpinionText.level("10 %", -1, "Das Kursziel"));
        assertEquals(Level.away(new BigDecimal("10")), OpinionText.level("+10 %", -1, "Das Kursziel"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "abc", "-100 %", "+2000 %", "0"})
    void refusesWhatIsNoLevel(String typed) {
        assertThrows(IllegalArgumentException.class, () -> OpinionText.level(typed, 1, "Das Kursziel"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"3 Monate|2027-03-30", "in 3 Monaten|2027-03-30", "3m|2027-03-30", "drei Monate|2027-03-30", "ein halbes Jahr|2027-06-30", "1 Jahr|2027-12-30",
            "6 Wochen|2027-02-10", "eine Woche|2027-01-06", "10 Tage|2027-01-09", "10|2027-01-09", "30.3.|2027-03-30", "30.03.27|2027-03-30", "30.03.2027|2027-03-30",
            "bis zum 30. März|2027-03-30", "31.12.|2026-12-31", "2027-03-30|2027-03-30", "5. Mai 2027|2027-05-05", "bis in 3 Monaten|2027-03-30", "ein Vierteljahr|2027-03-30"})
    void readsATime(String typed, LocalDate day) {
        assertEquals(java.time.temporal.ChronoUnit.DAYS.between(TODAY, day), OpinionText.days(typed, TODAY));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"bis Juni|2027-06-30", "Juni 2028|2028-06-30", "Ende Juni|2027-06-30", "bis Mitte Juni 27|2027-06-15", "Anfang Sept.|2027-09-05", "Februar 2028|2028-02-29",
            "Dezember|2026-12-31", "bis Ende des Jahres|2026-12-31", "Monatsende|2026-12-31", "bis 2028|2028-12-31", "Ende 2027|2027-12-31", "spätestens März|2027-03-31", "morgen|2026-12-31",
            "nächste Woche|2027-01-06"})
    void aMonthOrAYearLastsUntilItIsOver(String typed, LocalDate day) {
        assertEquals(java.time.temporal.ChronoUnit.DAYS.between(TODAY, day), OpinionText.days(typed, TODAY));
    }

    @Test
    void aMonthThatIsOverIsTheOneOfNextYear() {
        LocalDate lastOfJune = LocalDate.parse("2026-06-30");
        assertEquals(365, OpinionText.days("bis Juni", lastOfJune));
        assertEquals(1, OpinionText.days("bis Juni", lastOfJune.minusDays(1)));
        assertEquals(31, OpinionText.days("Monatsende", lastOfJune));
        assertEquals(350, OpinionText.days("Mitte Juni", lastOfJune));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "bald", "0 Tage", "30.02.2027", "29.12.2026", "10 Jahre", "Juni 2026", "Maikäfer", "bis 2035"})
    void refusesWhatIsNoTime(String typed) {
        assertThrows(IllegalArgumentException.class, () -> OpinionText.days(typed, TODAY));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"1|1 Tag", "5|5 Tage", "7|1 Woche", "28|4 Wochen", "31|1 Monat", "90|3 Monate", "126|05.05.27", "365|1 Jahr", "731|2 Jahre", "17|16.01.27"})
    void namesATimeTheWayOneSaysIt(int days, String said) {
        assertEquals(said, OpinionText.term(days, TODAY));
    }

    @Test
    void aTimeNobodyChoseIsOnlyNamedRoughly() {
        assertEquals("4 Monate", OpinionText.about(126));
        assertEquals("4 Wochen", OpinionText.about(28));
        assertEquals("1 Tag", OpinionText.about(1));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"3 Monate|in 3 Monaten", "10 Tage|in 10 Tagen", "2 Jahre|in 2 Jahren", "1 Woche|in 1 Woche", "4 Wochen|in 4 Wochen", "1 Jahr|in 1 Jahr", "16.01.27|bis 16.01.27"})
    void aTimeGoesIntoASentenceAndIsReadBack(String term, String said) {
        assertEquals(said, OpinionText.within(term));
        assertEquals(OpinionText.days(term, TODAY), OpinionText.days(said, TODAY));
    }

    @Test
    void everyOfferedTimeKeepsItsName() {
        for (String term : OpinionText.TERMS) assertEquals(term, OpinionText.term(OpinionText.days(term, TODAY), TODAY));
    }

    @Test
    void writesLevelsWithoutUselessDecimals() {
        assertEquals("212 $ (+10 %)", OpinionText.level(new BigDecimal("212.00"), new BigDecimal("192.7"), "USD"));
        assertEquals("96,50 € (−0,5 %)", OpinionText.level(new BigDecimal("96.5"), new BigDecimal("97"), "EUR"));
        assertEquals("97 €", OpinionText.level(new BigDecimal("97"), new BigDecimal("97"), "EUR"));
        assertEquals("24.300 Pkt.", OpinionText.price(new BigDecimal("24300"), "PKT"));
        assertEquals("4,2375 €", OpinionText.price(new BigDecimal("4.2375"), "EUR"));
        assertEquals("30. März", OpinionText.day(LocalDate.parse("2027-03-30"), TODAY));
        assertEquals("30. Dezember 2027", OpinionText.day(LocalDate.parse("2027-12-30"), TODAY));
    }
}
