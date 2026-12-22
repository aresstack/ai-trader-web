package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** History and live snapshots joined into one series: ordered, each candle once, corrections counted. */
class BarAssemblerTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final Listing LISTING = new Listing(new ListingId("TEST-A.TESTX"), "TEST-A", "TESTX", "Test", "EUR", BigDecimal.ONE);
    private static final TradingCalendar CALENDAR = TradingCalendar.weekdays(ZONE, LocalTime.of(9, 0), LocalTime.of(17, 30), null);
    /** Monday 2026-03-02, 10:00 Berlin. */
    private static final Instant T0 = Instant.parse("2026-03-02T09:00:00Z");

    private final BarAssembler bars = new BarAssembler(LISTING, AggregationPeriod.FIVE_MINUTES, CALENDAR, "Test");

    @Test
    void duplicatesAndDisorderBecomeOneOrderedSeries() {
        BarSeries series = bars.accept(snapshot(candle(10, "101"), candle(0, "100"), candle(5, "100.5"), candle(5, "100.6")),
                at(20), DataQuality.LIVE);

        assertEquals(List.of(at(0), at(5), at(10)), series.candles().stream().map(Candle::time).toList());
        assertEquals(0, new BigDecimal("100.6").compareTo(series.candles().get(1).close()), "the later delivery of a candle wins");
        assertEquals(1, bars.duplicates());
        assertEquals("Test", series.source());
        assertEquals(ZONE, series.zone());
        assertEquals(AggregationPeriod.FIVE_MINUTES, series.period());
    }

    @Test
    void runningCandleIsNotClosedUntilItsIntervalIsOver() {
        BarSeries running = bars.accept(snapshot(candle(0, "100"), candle(5, "101")), at(7), DataQuality.LIVE);
        assertFalse(running.bars().get(1).closed());
        assertEquals(1, running.closedCandles().size(), "only the finished candle may confirm a signal");
        assertEquals(2, running.candles().size(), "the chart still draws the running one");

        BarSeries later = bars.accept(snapshot(candle(0, "100"), candle(5, "101.4")), at(10), DataQuality.LIVE);
        assertTrue(later.bars().get(1).closed());
        assertEquals(0, later.bars().get(1).revision(), "a candle that changed while forming is not a correction");
    }

    @Test
    void providerEndTimeDecidesWhenGiven() {
        HistoricalDataSnapshot early = new HistoricalDataSnapshot(LISTING, AggregationPeriod.FIVE_MINUTES, List.of(candle(0, "100")), null, at(3));
        assertTrue(bars.accept(early, at(4), DataQuality.LIVE).bars().get(0).closed());
    }

    @Test
    void laterCorrectionOfAFinishedCandleCountsARevision() {
        bars.accept(snapshot(candle(0, "100"), candle(5, "101"), candle(10, "102")), at(11), DataQuality.LIVE);
        BarSeries corrected = bars.accept(snapshot(candle(0, "100"), candle(5, "101.2"), candle(10, "102.5")), at(12), DataQuality.LIVE);

        assertEquals(0, corrected.bars().get(0).revision());
        assertEquals(1, corrected.bars().get(1).revision(), "the finished candle was corrected");
        assertEquals(0, corrected.bars().get(2).revision(), "the running candle merely moved on");
        BarSeries again = bars.accept(snapshot(candle(0, "100"), candle(5, "101.2"), candle(10, "102.5")), at(13), DataQuality.LIVE);
        assertEquals(1, again.bars().get(1).revision(), "the same values again are no further correction");
    }

    @Test
    void snapshotReplacesItsRangeAndKeepsOlderCandles() {
        bars.accept(snapshot(candle(0, "100"), candle(5, "101"), candle(10, "102")), at(20), DataQuality.LIVE);
        BarSeries series = bars.accept(snapshot(candle(5, "101"), candle(15, "103")), at(21), DataQuality.LIVE);

        assertEquals(List.of(at(0), at(5), at(15)), series.candles().stream().map(Candle::time).toList(),
                "a candle the provider withdrew inside the covered range disappears");
        assertFalse(series.gaps());
    }

    @Test
    void holeBetweenOldAndNewDataIsReported() {
        bars.accept(snapshot(candle(0, "100"), candle(5, "101")), at(20), DataQuality.LIVE);
        BarSeries series = bars.accept(snapshot(candle(60, "105"), candle(65, "106")), at(70), DataQuality.LIVE);

        assertEquals(4, series.candles().size());
        assertTrue(series.gaps(), "what lies between the old and the new data is unknown");
    }

    @Test
    void dailyCandleStaysOpenUntilTheSessionEnds() {
        BarAssembler daily = new BarAssembler(LISTING, AggregationPeriod.ONE_DAY, CALENDAR, "Test");
        Instant open = Instant.parse("2026-03-02T08:00:00Z");
        HistoricalDataSnapshot snapshot = new HistoricalDataSnapshot(LISTING, AggregationPeriod.ONE_DAY,
                List.of(new Candle(open, new BigDecimal("100"), new BigDecimal("101"), new BigDecimal("99"), new BigDecimal("100.5"), 10L)), null, null);

        assertFalse(daily.accept(snapshot, Instant.parse("2026-03-02T16:29:00Z"), DataQuality.LIVE).bars().get(0).closed());
        assertTrue(daily.accept(snapshot, Instant.parse("2026-03-02T16:30:00Z"), DataQuality.LIVE).bars().get(0).closed(),
                "17:30 in Berlin ends the session");
    }

    @Test
    void staleSeriesKeepsItsCandles() {
        bars.accept(snapshot(candle(0, "100")), at(20), DataQuality.LIVE);
        BarSeries stale = bars.current(at(30), DataQuality.STALE);
        assertEquals(DataQuality.STALE, stale.quality());
        assertEquals(1, stale.candles().size());
    }

    private static Instant at(int minutes) {
        return T0.plus(Duration.ofMinutes(minutes));
    }

    private static Candle candle(int minutes, String close) {
        BigDecimal price = new BigDecimal(close);
        return new Candle(at(minutes), price, price, price, price, 100L);
    }

    private static HistoricalDataSnapshot snapshot(Candle... candles) {
        return new HistoricalDataSnapshot(LISTING, AggregationPeriod.FIVE_MINUTES, List.of(candles), null, null);
    }
}
