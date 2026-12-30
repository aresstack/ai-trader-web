package com.aresstack.aitrader.analysis;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Invented exchange rates for tests: a rate for every day up to the test's present. */
public final class TestRates {
    private TestRates() {
    }

    /** One rate for the whole time, e.g. 1.25 dollars per euro. */
    public static CurrencyRates constant(Clock clock, String currency, double perEuro) {
        LocalDate today = clock.instant().atZone(ZoneId.of("Europe/Berlin")).toLocalDate();
        return stepped(clock, currency, Map.of(today.minusYears(5), perEuro));
    }

    /** Units of the currency per euro, each from its day on until the next one. */
    public static CurrencyRates stepped(Clock clock, String currency, Map<LocalDate, Double> perEuroFrom) {
        TreeMap<LocalDate, Double> steps = new TreeMap<>(perEuroFrom);
        LocalDate today = clock.instant().atZone(ZoneId.of("Europe/Berlin")).toLocalDate();
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = steps.firstKey(); !day.isAfter(today); day = day.plusDays(1)) days.add(day);
        double[] values = days.stream().mapToDouble(day -> steps.floorEntry(day).getValue()).toArray();
        return new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Testkurs", days, Map.of(currency, values))), clock, Runnable::run);
    }
}
