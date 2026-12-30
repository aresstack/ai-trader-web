package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** What today's price and volume are measured by, on invented candles: 100 pieces an hour from nine on, 1,000 in the last. */
class VenueHistoriesTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final LocalDate TODAY = LocalDate.of(2026, 1, 14);
    private static final Listing XETRA = new Listing(new ListingId("DEMO.ETR"), "DEMO", "ETR", "Demo Xetra", "EUR", null);
    private static final Instrument SHARE = new Instrument("DEMO", "Demo AG", "Demo Xetra", "EUR", "", "", null, List.of("ETR"), "", "Aktie", "");

    private final List<HistoryRequest> asked = new ArrayList<>();
    private Instant now = at(TODAY, 11, 30);
    private boolean fails;

    private VenueHistories histories() {
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return BERLIN; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return now; }
        };
        return new VenueHistories((listing, request) -> {
            asked.add(request);
            if (fails && request.period() != AggregationPeriod.ONE_DAY) throw new IllegalStateException("not there");
            return request.period() == AggregationPeriod.ONE_DAY ? days(request.startDate()) : hours(request.startDate());
        }, clock);
    }

    @Test void theVolumeIsMeasuredByTheSameTimeOfTheLastDays() {
        UsualVolume usual = histories().load(SHARE, XETRA).volume().orElseThrow();
        assertEquals(new BigDecimal("1800"), usual.day());
        assertEquals(new BigDecimal("250"), usual.until(now), "two and a half hours at 100 pieces each");
        assertEquals(2, usual.times(new BigDecimal(500), now).orElseThrow(), 0.01, "today itself does not count for what is usual");
        assertEquals(0.5, usual.times(new BigDecimal(900), null).orElseThrow(), 0.01, "a day that is over is measured by whole days");
        assertTrue(usual.times(new BigDecimal(3), at(TODAY, 9, 5)).isEmpty(), "in the first minutes one trade would be a sensation");
        assertEquals("doppelt so viel wie üblich", UsualVolume.words(2.1));
        assertEquals("25-mal so viel wie üblich", UsualVolume.words(25));
        assertEquals("mehr als üblich", UsualVolume.words(1.4));
        assertEquals("wie üblich", UsualVolume.words(0.9));
        assertEquals("weniger als üblich", UsualVolume.words(0.6));
        assertEquals("viel weniger als üblich", UsualVolume.words(0.1));
    }

    @Test void theYearEndsBeforeToday() {
        var year = histories().load(SHARE, XETRA).year().orElseThrow();
        assertEquals(new BigDecimal("80"), year.low());
        assertEquals(LocalDate.of(2025, 6, 2), year.lowOn());
        assertEquals(new BigDecimal("101"), year.high());
        assertTrue(year.wholeYear(TODAY));
    }

    @Test void itIsReadOncePerTradingDayAndAgainAfterAFailure() {
        VenueHistories histories = histories();
        assertTrue(histories.known(SHARE, XETRA).isEmpty());
        fails = true;
        assertTrue(histories.load(SHARE, XETRA).volume().isEmpty());
        assertTrue(histories.load(SHARE, XETRA).year().isPresent(), "one part that fails does not take the other away");
        fails = false;
        histories.load(SHARE, XETRA);
        int before = asked.size();
        histories.load(SHARE, XETRA);
        assertTrue(histories.known(SHARE, XETRA).orElseThrow().volume().isPresent());
        assertEquals(before, asked.size());
        now = at(TODAY.plusDays(1), 10, 0);
        assertTrue(histories.known(SHARE, XETRA).isEmpty(), "yesterday belongs to the past now");
        histories.load(SHARE, XETRA);
        assertEquals(before + 2, asked.size());
    }

    @Test void aVenueWhereNobodyTradesHasNoUsualVolume() {
        List<Candle> quiet = List.of(new Candle(at(TODAY.minusDays(1), 10, 0), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, 50));
        assertTrue(UsualVolume.of(quiet, AggregationPeriod.ONE_HOUR, BERLIN, TODAY).isEmpty());
    }

    private static List<LocalDate> tradingDays(LocalDate from) {
        return from.datesUntil(TODAY.plusDays(1)).filter(day -> day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY).toList();
    }

    private static List<Candle> days(LocalDate from) {
        return tradingDays(from).stream().map(day -> {
            BigDecimal low = day.equals(LocalDate.of(2025, 6, 2)) ? new BigDecimal("80") : day.equals(TODAY) ? new BigDecimal("50") : new BigDecimal("99");
            return new Candle(at(day, 0, 0), new BigDecimal(100), new BigDecimal(101), low, new BigDecimal(100), 1800);
        }).toList();
    }

    private static List<Candle> hours(LocalDate from) {
        List<Candle> candles = new ArrayList<>();
        for (LocalDate day : tradingDays(from)) {
            for (int hour = 9; hour <= 17; hour++) {
                BigDecimal price = new BigDecimal(100);
                candles.add(new Candle(at(day, hour, 0), price, price, price, price, day.equals(TODAY) ? 77_777 : hour == 17 ? 1000 : 100));
            }
        }
        return candles;
    }

    private static Instant at(LocalDate day, int hour, int minute) {
        return day.atTime(LocalTime.of(hour, minute)).atZone(BERLIN).toInstant();
    }
}
