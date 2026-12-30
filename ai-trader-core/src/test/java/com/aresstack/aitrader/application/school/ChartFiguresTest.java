package com.aresstack.aitrader.application.school;

import com.aresstack.aitrader.application.school.ChartFigures.Place;
import com.aresstack.aitrader.application.school.ChartFigures.Shape;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.school.Act;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** A lesson finds its figures in whatever chart the user has. */
class ChartFiguresTest {
    private static final Instant START = Instant.parse("2026-03-02T08:00:00Z");

    /** Candles of the height 1 around these prices, with a turnover of 100 each. */
    private static List<Candle> candles(double... middles) {
        List<Candle> candles = new ArrayList<>();
        for (int index = 0; index < middles.length; index++) candles.add(candle(index, middles[index], 0.5, 100));
        return candles;
    }

    private static Candle candle(int index, double middle, double half, double volume) {
        return new Candle(START.plus(Duration.ofMinutes(index)), BigDecimal.valueOf(middle), BigDecimal.valueOf(middle + half),
                BigDecimal.valueOf(middle - half), BigDecimal.valueOf(middle), BigDecimal.valueOf(volume));
    }

    private static Place found(Act.Figure figure, List<Candle> candles) {
        return ChartFigures.find(figure, candles).orElseThrow();
    }

    @Test void aSupportIsWhereThePriceTurnedUpMostOften() {
        // Three times down to about 100, once to 97 long ago, now at 106.
        List<Candle> candles = candles(105, 103, 97.5, 103, 107, 104, 100.6, 104, 108, 104, 100.5, 104, 109, 105, 100.4, 104, 107, 106);
        Place support = found(Act.Figure.SUPPORT, candles);
        assertEquals(Shape.LEVEL, support.shape());
        assertEquals(100, support.from().price(), 0.2);
        Place resistance = found(Act.Figure.RESISTANCE, candles);
        assertTrue(resistance.from().price() > 107, () -> resistance.toString());
    }

    @Test void withoutATurnTheOutermostPriceCounts() {
        List<Candle> rise = candles(100, 101, 102, 103, 104, 105, 106, 107);
        assertEquals(99.5, found(Act.Figure.SUPPORT, rise).from().price(), 1e-9);
        assertEquals(107.5, found(Act.Figure.RESISTANCE, rise).from().price(), 1e-9);
    }

    @Test void aTrendLineLiesUnderARiseAndOverAFall() {
        List<Candle> rise = candles(100, 103, 102, 101.5, 104, 106, 104.5, 103.5, 106, 108, 106.5, 105.5, 108, 110, 109, 111);
        Place under = found(Act.Figure.TREND_LINE, rise);
        assertEquals(Shape.LINE, under.shape());
        assertTrue(under.to().time().isAfter(under.from().time()));
        assertTrue(under.to().price() > under.from().price());
        double step = (under.to().price() - under.from().price()) / Duration.between(under.from().time(), under.to().time()).toMinutes();
        for (Candle candle : rise) {
            double minutes = Duration.between(under.from().time(), candle.time()).toMinutes();
            if (minutes >= 0) assertTrue(candle.low().doubleValue() >= under.from().price() + step * minutes - 0.51, () -> "crossed at " + candle);
        }
        Place over = found(Act.Figure.TREND_LINE, candles(111, 109, 110, 108, 105.5, 106.5, 108, 106, 103.5, 104.5, 106, 104, 101.5, 102, 103, 100));
        assertTrue(over.to().price() < over.from().price());
    }

    @Test void aPriceThatTurnedHasItsLineSinceTheTurn() {
        // Fell for long and rises since: no line over the highs holds, one under the lows of the rise does.
        List<Candle> turned = candles(120, 122, 118, 119, 115, 112, 108, 103, 97, 90, 93, 96, 94, 92.5, 95, 98, 101, 99, 97.5, 100, 104, 107);
        Place under = found(Act.Figure.TREND_LINE, turned);
        assertFalse(under.from().time().isBefore(turned.get(9).time()), "the fall before has nothing to do with it");
        assertTrue(under.to().price() > under.from().price());
        // The other way round: rose for long and falls since.
        List<Candle> fell = candles(90, 88, 92, 91, 95, 98, 102, 107, 113, 120, 117, 114, 116, 117.5, 115, 112, 109, 111, 112.5, 110, 106, 103);
        Place over = found(Act.Figure.TREND_LINE, fell);
        assertFalse(over.from().time().isBefore(fell.get(9).time()));
        assertTrue(over.to().price() < over.from().price());
    }

    @Test void aCrashAtTheEndLeavesTheLineThatHeldUntilThen() {
        List<Double> middles = new ArrayList<>();
        // Six steps upwards, each with a setback.
        for (int step = 0; step < 6; step++) for (double by : new double[] {0, 1.5, 3, 4, 3, 2}) middles.add(100 + step * 3 + by);
        // Two days down through everything, two days back above it.
        for (double after : new double[] {105, 84, 100, 126}) middles.add(after);
        List<Candle> crash = candles(middles.stream().mapToDouble(Double::doubleValue).toArray());
        Place line = found(Act.Figure.TREND_LINE, crash);
        assertTrue(line.to().price() > line.from().price());
        assertTrue(line.to().time().isBefore(crash.get(36).time()), () -> line.toString());
    }

    @Test void singleCandlesAreFoundByTheirSize() {
        List<Candle> candles = new ArrayList<>(candles(100, 101, 102, 101, 100));
        candles.set(1, candle(1, 101, 3, 100));
        candles.set(3, candle(3, 101, 0.5, 900));
        assertEquals(candles.get(1).time(), found(Act.Figure.WIDEST_CANDLE, candles).from().time());
        assertEquals(candles.get(3).time(), found(Act.Figure.MOST_VOLUME, candles).from().time());
        assertEquals(candles.get(4).time(), found(Act.Figure.LAST_CANDLE, candles).from().time());
        assertEquals(100, found(Act.Figure.LAST_PRICE, candles).from().price());
    }

    @Test void nothingIsInvented() {
        assertEquals(Optional.empty(), ChartFigures.find(Act.Figure.LAST_CANDLE, List.of()));
        assertEquals(Optional.empty(), ChartFigures.find(Act.Figure.SUPPORT, candles(100, 101)));
        List<Candle> index = List.of(candle(0, 100, 0.5, 0), candle(1, 101, 0.5, 0));
        assertEquals(Optional.empty(), ChartFigures.find(Act.Figure.MOST_VOLUME, index));
    }
}
