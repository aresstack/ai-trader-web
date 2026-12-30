package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChartAxisTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    @Test void choosesNiceStepsAndDecimals() {
        AxisTicks ticks = AxisTicks.between(18_012.3, 18_187.9, 5);
        assertEquals(50, ticks.step());
        assertEquals(List.of(18_050.0, 18_100.0, 18_150.0), ticks.values());
        assertEquals(0, ticks.decimals());
        assertEquals(2, AxisTicks.between(1.231, 1.289, 4).decimals());
        assertEquals(0.025, AxisTicks.niceStep(0.021), 1e-12);
        assertTrue(AxisTicks.between(5, 5, 4).values().isEmpty());
        assertEquals("18.050,00", AxisTicks.priceFormat(2).format(18_050));
        assertEquals("1,2 Mio", AxisTicks.compactVolume(1_234_567));
    }

    @Test void keepsLatestCandlesVisibleWhileUpdating() {
        ChartViewport viewport = new ChartViewport();
        viewport.resize(250);
        assertEquals(150, viewport.first());
        assertEquals(100, viewport.count());
        viewport.resize(251);
        assertEquals(151, viewport.first());
        viewport.panCandles(-50);
        viewport.resize(252);
        assertEquals(101, viewport.first(), "history browsing must not jump to the end");
        viewport.showLatest();
        assertEquals(152, viewport.first());
    }

    @Test void zoomsAroundAnchorAndSwitchesToManualPrice() {
        ChartViewport viewport = new ChartViewport();
        viewport.resize(250);
        viewport.zoomTime(0.5, 1);
        assertEquals(50, viewport.count());
        assertEquals(200, viewport.first());
        viewport.zoomTime(100, 0.5);
        assertEquals(250, viewport.count());
        assertEquals(0, viewport.first());
        assertFalse(viewport.manualPrice());
        viewport.zoomPrice(0.5, 100, 90, 110);
        assertTrue(viewport.manualPrice());
        assertEquals(95, viewport.priceMinimum(), 1e-9);
        assertEquals(105, viewport.priceMaximum(), 1e-9);
        viewport.autoPrice();
        assertFalse(viewport.manualPrice());
    }

    @Test void zoomKeepsTheCandleUnderTheAnchorAlsoBeyondTheEndsOfTheSeries() {
        for (int size : new int[] {3, 40, 250, 1000}) {
            for (double ratio : new double[] {0, 0.03, 0.5, 0.97}) {
                ChartViewport viewport = new ChartViewport();
                viewport.resize(size);
                int candle = viewport.start() + (int) Math.floor(ratio * viewport.slots());
                for (int i = 0; i < 6; i++) {
                    viewport.zoomTime(1.25, ratio * viewport.slots(), viewport.slots(), 1);
                    assertEquals(candle, viewport.start() + (int) Math.floor(ratio * viewport.slots()),
                            size + " candles, anchor " + ratio + ", out " + i);
                    assertTrue(viewport.count() > 0, "candles stay in view");
                }
                for (int i = 0; i < 20; i++) {
                    viewport.zoomTime(0.8, ratio * viewport.slots(), viewport.slots(), 1);
                    assertEquals(candle, viewport.start() + (int) Math.floor(ratio * viewport.slots()),
                            size + " candles, anchor " + ratio + ", in " + i);
                }
            }
        }
    }

    @Test void newCandlesFillFreeSlotsBeforeTheWindowFollows() {
        ChartViewport viewport = new ChartViewport();
        viewport.resize(250);
        viewport.zoomTime(1.25, 50, 100, 1);
        int start = viewport.start();
        int free = viewport.start() + viewport.slots() - 250;
        assertTrue(free > 0, "zooming out at the latest candles leaves room right of them");
        viewport.resize(250 + free);
        assertEquals(start, viewport.start(), "room is filled, nothing moves");
        viewport.resize(251 + free);
        assertEquals(start + 1, viewport.start(), "then the window follows the latest candle");
        assertEquals(0, viewport.lead());
    }

    @Test void heldPriceRangeGivesWayOnlyToAPriceOutsideAndOnlyOnce() {
        ChartViewport viewport = new ChartViewport();
        viewport.resize(100);
        viewport.holdPrice(90, 110);
        viewport.keepInView(109.9);
        assertEquals(110, viewport.priceMaximum(), 1e-9, "a price near the edge moves nothing");
        viewport.keepInView(120);
        double widened = viewport.priceMaximum();
        assertTrue(widened > 120);
        for (int i = 0; i < 50; i++) viewport.keepInView(120);
        assertEquals(widened, viewport.priceMaximum(), 1e-9, "the same price again does not let the range creep");
        assertEquals(90, viewport.priceMinimum(), 1e-9);
        viewport.panPrice(5, viewport.priceMinimum(), viewport.priceMaximum());
        double chosen = viewport.priceMaximum();
        viewport.keepInView(500);
        assertEquals(chosen, viewport.priceMaximum(), 1e-9, "a range the user moved stays");
    }

    @Test void shorterSeriesKeepsTheWindowFilled() {
        ChartViewport viewport = new ChartViewport();
        viewport.resize(192);
        viewport.panCandles(-40);
        viewport.zoomTime(0.8, 0.5);
        viewport.resize(64);
        assertEquals(0, viewport.first());
        assertEquals(64, viewport.count());
    }

    @Test void aSeriesWithoutItsFirstDayKeepsTheCandlesInView() {
        ChartViewport viewport = new ChartViewport();
        viewport.resize(290);
        viewport.panCandles(-90);
        assertEquals(100, viewport.first());
        viewport.shift(58);
        viewport.resize(233);
        assertEquals(42, viewport.first(), "the same candles, 58 places further left");
        assertEquals(100, viewport.count());
        // At the end it follows the latest candle, and a series on screen as a whole stays whole.
        viewport.showLatest();
        viewport.shift(58);
        viewport.resize(176);
        assertEquals(76, viewport.first());
        ChartViewport whole = new ChartViewport();
        whole.setUsual(2000);
        whole.resize(290);
        whole.shift(58);
        whole.resize(233);
        assertEquals(0, whole.start());
        assertEquals(233, whole.slots());
        whole.shift(-58);
        whole.resize(291);
        assertEquals(291, whole.slots());
        // Nothing of the old series is left: the picture starts anew.
        whole.shift(500);
        whole.resize(10);
        assertEquals(0, whole.first());
        assertEquals(10, whole.count());
    }

    @Test void marksSessionDaysOnIntradayAxis() {
        List<Candle> candles = new ArrayList<>();
        ZonedDateTime start = ZonedDateTime.of(2026, 12, 15, 9, 0, 0, 0, BERLIN);
        for (int day = 0; day < 2; day++) {
            for (int i = 0; i < 100; i++) candles.add(candle(start.plusDays(day).plusMinutes(5L * i).toInstant()));
        }
        List<TimeTicks.Tick> ticks = TimeTicks.select(candles, 0, candles.size(), 4, 90, false, BERLIN);
        assertEquals("Di 15.12.", ticks.get(0).label());
        assertFalse(ticks.get(0).newDay(), "no line at the left edge");
        TimeTicks.Tick boundary = ticks.stream().filter(TimeTicks.Tick::newDay).findFirst().orElseThrow();
        assertEquals(100, boundary.index());
        assertEquals("Mi 16.12.", boundary.label());
        assertTrue(ticks.stream().anyMatch(tick -> tick.label().equals("12:00")));
        assertEquals("16.12.26", TimeTicks.select(candles, 100, 1, 10, 90, true, BERLIN).get(0).label());
        // Between the first candle in view and the next day the labels stand at round times.
        List<Candle> minutes = new ArrayList<>();
        for (int i = 0; i < 510; i++) minutes.add(candle(Instant.parse("2026-12-15T08:07:00Z").plusSeconds(60L * i)));
        assertEquals(List.of("Di 15.12.", "12:00", "14:00", "16:00"),
                TimeTicks.select(minutes, 0, 510, 0.9, 90, false, BERLIN).stream().map(TimeTicks.Tick::label).toList());
        assertEquals(List.of("Di 15.12. 09:12", "09:30", "09:45", "10:00"),
                TimeTicks.select(minutes, 5, 60, 8, 90, false, BERLIN).stream().map(TimeTicks.Tick::label).toList());
    }

    @Test void aTradingDayInNewYorkGoesOnAfterMidnightHere() {
        ZoneId newYork = ZoneId.of("America/New_York");
        List<Candle> candles = new ArrayList<>();
        // Two evenings until two in the morning here, the second one is a Wednesday in New York.
        for (String evening : List.of("2026-12-15T21:00:00Z", "2026-12-16T21:00:00Z")) {
            for (int i = 0; i < 48; i++) candles.add(candle(Instant.parse(evening).plusSeconds(300L * i)));
        }
        List<TimeTicks.Tick> ticks = TimeTicks.select(candles, 0, candles.size(), 10, 90, false, BERLIN, false, at -> at.atZone(newYork).toLocalDate());
        assertEquals(List.of("Di 15.12.", "23:00", "00:00", "01:00", "Mi 16.12.", "23:00", "00:00", "01:00"), ticks.stream().map(TimeTicks.Tick::label).toList());
        assertEquals(List.of(48), ticks.stream().filter(TimeTicks.Tick::newDay).map(TimeTicks.Tick::index).toList(), "midnight here is no new day");
        // A view that starts within the day says which day it is.
        assertEquals("Di 15.12. 00:30", TimeTicks.select(candles, 30, 10, 10, 90, false, BERLIN, false, at -> at.atZone(newYork).toLocalDate()).getFirst().label());
    }

    @Test void daysWithoutRoomKeepTheirLineOnly() {
        List<Candle> candles = new ArrayList<>();
        for (int day = 1; day <= 6; day++) {
            for (int i = 0; i < 8; i++) candles.add(candle(ZonedDateTime.of(2026, 12, day, 9 + i, 0, 0, 0, BERLIN).toInstant()));
        }
        List<TimeTicks.Tick> ticks = TimeTicks.select(candles, 0, candles.size(), 5, 90, false, BERLIN);
        assertEquals(5, ticks.stream().filter(TimeTicks.Tick::newDay).count());
        assertEquals(List.of("Di 01.12.", "", "Do 03.12.", "", "Sa 05.12.", ""), ticks.stream().map(TimeTicks.Tick::label).toList());
    }

    @Test void includesSecondsOnAxisAndCrosshair() {
        var time = Instant.parse("2026-12-22T07:05:07Z");
        var series = List.of(candle(time), candle(time.plusSeconds(1)));
        var ticks = TimeTicks.select(series, 0, 2, 170, 125, false, BERLIN, true, at -> at.atZone(BERLIN).toLocalDate());
        assertEquals("Di 22.12. 08:05:07", ticks.getFirst().label());
        assertEquals("08:05:08", ticks.getLast().label());
        assertEquals("22.12.26 08:05:07", TimeTicks.crosshairLabel(series.getFirst(), false, BERLIN, true));
    }

    private static Candle candle(Instant time) {
        return new Candle(time, BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ONE);
    }
}
