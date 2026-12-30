package com.aresstack.aitrader.application.trading.desk;

import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A source that gives days only for the last years and weeks for everything longer, without saying so. */
class PastBarsTest {
    private static final Listing LISTING = new Listing(new ListingId("DEMO.X"), "DEMO", "X", "Demo", "EUR", null);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);

    private final List<LocalDate> asked = new ArrayList<>();

    private TradingData source(int yearsOfDays) {
        return (TradingData) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {TradingData.class}, (proxy, method, arguments) -> {
            if (!method.getName().equals("bars")) throw new UnsupportedOperationException(method.getName());
            HistoryRequest request = (HistoryRequest) arguments[1];
            asked.add(request.startDate());
            boolean weeks = request.startDate().isBefore(TODAY.minusYears(yearsOfDays));
            List<Candle> candles = new ArrayList<>();
            for (LocalDate day = request.startDate(); !day.isAfter(TODAY); day = day.plusDays(1)) {
                if (weeks ? day.getDayOfWeek() != DayOfWeek.MONDAY : day.getDayOfWeek().getValue() > 5) continue;
                candles.add(new Candle(day.atStartOfDay(ZoneOffset.UTC).toInstant(), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, 1L));
            }
            return BarSeries.ofClosed(LISTING, AggregationPeriod.ONE_DAY, ZoneOffset.UTC, candles, "Test", DataQuality.LIVE, Instant.EPOCH);
        });
    }

    @Test void aLongRangeAnsweredInWeeksIsAskedForShorter() {
        BarSeries bars = PastBars.daily(source(3), LISTING, TODAY.minusYears(10), TODAY);
        assertEquals(List.of(TODAY.minusYears(10), TODAY.minusYears(5), TODAY.minusYears(3)), asked);
        assertTrue(bars.bars().size() > 700, "three years of days: " + bars.bars().size());
    }

    @Test void daysAreTakenAsTheyComeAndNothingIsAskedTwice() {
        assertTrue(PastBars.daily(source(10), LISTING, TODAY.minusYears(6), TODAY).bars().size() > 1500);
        assertEquals(1, asked.size());
        // A range shorter than the steps is not made longer.
        asked.clear();
        assertTrue(PastBars.daily(source(0), LISTING, TODAY.minusYears(2), TODAY).isEmpty(), "weeks are never taken for days");
        assertEquals(List.of(TODAY.minusYears(2), TODAY.minusYears(1)), asked);
    }
}
