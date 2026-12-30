package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** A chart whose dates are not to be seen, with room for candles still to come and for prices beside them. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChartNamedAxisTest {
    private static final int ASKED = 99;

    @Test void namesStandWhereTheDatesWere() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            onFx(() -> {
                namesReplaceTheDates();
                theWindowLeavesRoomThatNewCandlesFill();
                pricesBesideTheCandlesAreInView();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    private static void namesReplaceTheDates() {
        CandleChart chart = chart(100);
        List<String> readouts = new ArrayList<>();
        chart.setOnReadout(readout -> readouts.add(readout.candle()));
        chart.renderAt(900, 420);
        assertTrue(readouts.get(readouts.size() - 1).startsWith("10.04.01"), "the date as ever: " + readouts);
        Set<Integer> asked = new TreeSet<>();
        chart.setTimeNames(new CandleChart.TimeNames() {
            @Override public String name(int index) {
                asked.add(index);
                return index == ASKED ? "Stichtag" : (index > ASKED ? "+" : "−") + Math.abs(index - ASKED);
            }

            @Override public int origin() {
                return ASKED;
            }
        });
        chart.showWindow(20, 120);
        chart.renderAt(900, 420);
        assertTrue(readouts.get(readouts.size() - 1).startsWith("Stichtag   O"), readouts.toString());
        assertEquals(List.of(29, 39, 49, 59, 69, 79, 89, 99, 109, 119, 129, 139), List.copyOf(asked),
                "even steps from the day asked about, also over the empty places");
        CandleChart copy = chart.printCopy();
        asked.clear();
        copy.renderAt(900, 420);
        assertTrue(asked.contains(ASKED), "a printed copy shows no dates either");
        chart.setTimeNames(null);
        chart.renderAt(900, 420);
        assertTrue(readouts.get(readouts.size() - 1).startsWith("10.04.01"), "the dates are back");
    }

    private static void theWindowLeavesRoomThatNewCandlesFill() {
        CandleChart chart = chart(100);
        chart.showWindow(40, 100);
        chart.renderAt(900, 420);
        assertEquals(60, chart.visibleCandles().size());
        double before = chart.projection().xOfIndex(60);
        chart.setCandles(candles(130));
        chart.renderAt(900, 420);
        assertEquals(90, chart.visibleCandles().size(), "the room is filled first");
        assertEquals(before, chart.projection().xOfIndex(60), 0.01, "and nothing moves meanwhile");
        chart.setCandles(candles(145));
        chart.renderAt(900, 420);
        assertEquals(100, chart.visibleCandles().size());
        assertEquals(145, chart.projection().candleCount());
        assertTrue(chart.projection().xOfIndex(144) < chart.projection().right(), "then the window follows");
    }

    private static void pricesBesideTheCandlesAreInView() {
        CandleChart chart = chart(100);
        chart.renderAt(900, 420);
        assertTrue(lowest(chart) > 80, "80 is far below everything shown");
        chart.includePrices(80, Double.NaN, 0);
        chart.renderAt(900, 420);
        assertTrue(lowest(chart) < 80, "a price that is none changes nothing");
        assertTrue(lowest(chart) > 70);
        chart.includePrices(90);
        chart.renderAt(900, 420);
        assertTrue(lowest(chart) > 85, "another call replaces the prices");
        chart.setPriceAutomatic(false);
        chart.includePrices(50);
        chart.renderAt(900, 420);
        assertTrue(lowest(chart) > 85, "a range the user chose stays");
        chart.setPriceAutomatic(true);
        chart.renderAt(900, 420);
        assertTrue(lowest(chart) < 50);
    }

    private static double lowest(CandleChart chart) {
        return chart.projection().price(chart.projection().bottom());
    }

    private static CandleChart chart(int count) {
        CandleChart chart = new CandleChart();
        chart.setPeriod(AggregationPeriod.ONE_DAY);
        chart.setCandles(candles(count));
        return chart;
    }

    /** Prices between 98 and 102, a candle a day from the first of January 2001. */
    private static List<Candle> candles(int count) {
        List<Candle> candles = new ArrayList<>();
        Instant start = Instant.parse("2001-01-01T12:00:00Z");
        for (int i = 0; i < count; i++) {
            double close = 100 + Math.sin(i / 5.0);
            candles.add(new Candle(start.plus(i, ChronoUnit.DAYS), price(close - 0.3), price(close + 1), price(close - 1), price(close), 1000));
        }
        return candles;
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
