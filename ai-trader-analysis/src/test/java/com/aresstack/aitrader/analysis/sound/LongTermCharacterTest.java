package com.aresstack.aitrader.analysis.sound;

import com.aresstack.aitrader.analysis.sound.LongTermCharacter.Kind;
import com.aresstack.aitrader.analysis.sound.LongTermCharacter.Measure;
import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.DoubleUnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LongTermCharacterTest {
    private static final Instant START = Instant.parse("2019-01-02T16:30:00Z");

    /**
     * Daily candles over the given years: the design gives the log of the price for a year, and a
     * fluctuation that keeps returning to the design is laid over it, as a real course has it.
     */
    private static List<Candle> course(double years, double yearlyFluctuation, long seed, DoubleUnaryOperator design) {
        Random random = new Random(seed);
        int days = (int) Math.round(years * 365.25);
        double daily = yearlyFluctuation / Math.sqrt(254), stray = 0.05, pull = daily * daily / (2 * stray * stray), noise = 0;
        List<Candle> candles = new ArrayList<>();
        for (int day = 0; day <= days; day++) {
            Instant time = START.plus(day, ChronoUnit.DAYS);
            int weekday = time.atZone(java.time.ZoneOffset.UTC).getDayOfWeek().getValue();
            if (weekday > 5) continue;
            noise = noise * (1 - pull) + random.nextGaussian() * daily;
            BigDecimal price = BigDecimal.valueOf(100 * Math.exp(design.applyAsDouble(day / 365.25) + noise));
            candles.add(new Candle(time, price, price, price, price, 0L));
        }
        return candles;
    }

    /** Straight lines in the log between (year, multiple of the first price) points. */
    private static DoubleUnaryOperator through(double... points) {
        return year -> {
            for (int i = 2; i < points.length; i += 2) {
                if (year <= points[i] || i == points.length - 2) {
                    double share = (year - points[i - 2]) / (points[i] - points[i - 2]);
                    return Math.log(points[i - 1]) + share * (Math.log(points[i + 1]) - Math.log(points[i - 1]));
                }
            }
            return 0;
        };
    }

    private static LongTermCharacter of(List<Candle> candles) {
        return LongTermCharacter.of(candles, candles.size());
    }

    private static final List<Candle> STEADY = course(8, 0.17, 1, through(0, 1, 8, 2.1));
    private static final List<Candle> PENDULUM = course(8, 0.16, 2, year -> 0.16 * Math.sin(2 * Math.PI * year / 2.7));
    private static final List<Candle> STEEP = course(8, 0.35, 3, through(0, 1, 4.8, 1.3, 7.3, 9, 8, 6.3));
    private static final List<Candle> DECAY = course(8, 0.28, 4, through(0, 1, 2.6, 1.7, 4.5, 1, 6.5, 0.6, 8, 0.5));
    private static final List<Candle> VALLEY = course(8, 0.26, 5, through(0, 1, 1.5, 0.9, 3.6, 0.42, 5, 0.5, 8, 0.95));

    @Test void theFiveClassesAndWhatFitsNone() {
        assertEquals(Kind.STEADY_RISE, of(STEADY).kind());
        assertEquals(Kind.PENDULUM, of(PENDULUM).kind());
        assertEquals(Kind.STEEP_RISE, of(STEEP).kind());
        assertEquals(Kind.DECAY, of(DECAY).kind());
        assertEquals(Kind.RECOVERY, of(VALLEY).kind(), of(VALLEY).toString());
        assertEquals(Measure.RECOVERED, of(VALLEY).reason().measure());
        assertTrue(of(VALLEY).valleyDepth() > 0.5 && of(VALLEY).recovered() > 0.8, of(VALLEY).toString());
        // A slow rise that turned flat: too little growth for a steady rise, too few swings for a pendulum.
        List<Candle> unclear = course(8, 0.1, 7, through(0, 1, 4, 1.3, 8, 1.3));
        assertEquals(Kind.NEUTRAL, of(unclear).kind(), of(unclear).toString());
        assertEquals(Measure.UNCLEAR, of(unclear).reason().measure());
    }

    @Test void theReasonNamesTheFigureThatDecided() {
        LongTermCharacter steep = of(STEEP);
        assertEquals(Measure.RISE_FACTOR, steep.reason().measure());
        assertTrue(steep.riseFactor() > 5 && steep.riseYears() <= 3, steep.toString());
        assertTrue(steep.reason().text().contains("-Fache gestiegen"), steep.reason().text());

        LongTermCharacter decay = of(DECAY);
        assertEquals(Measure.BELOW_HIGH, decay.reason().measure());
        assertEquals(decay.belowHigh(), decay.reason().value(), 1e-12);
        assertTrue(decay.belowHigh() > 0.6 && decay.highYearsAgo() > 4, decay.toString());
        assertTrue(decay.reason().text().matches("\\d+ % unter dem Hoch von vor \\d,\\d Jahren"), decay.reason().text());

        assertEquals(Measure.YEARLY_GROWTH, of(STEADY).reason().measure());
        assertEquals(0.097, of(STEADY).yearlyGrowth(), 0.02);
        assertEquals(Measure.SWING_RANGE, of(PENDULUM).reason().measure());
    }

    @Test void noClassBelowFourYearsOfPrices() {
        LongTermCharacter young = of(course(3, 0.17, 1, through(0, 1, 3, 2.5)));
        assertEquals(Kind.NEUTRAL, young.kind());
        assertEquals(Measure.YEARS_OF_HISTORY, young.reason().measure());
        assertEquals(3, young.reason().value(), 0.05);
        assertEquals(Kind.NEUTRAL, of(List.of()).kind());
        assertEquals(Kind.NEUTRAL, LongTermCharacter.of(null, 0).kind());
    }

    @Test void thePositionLiesBetweenLowAndHigh() {
        assertTrue(of(STEADY).position() > 0.85, "near the high");
        assertTrue(of(DECAY).position() < 0.15, "near the low");
        double middle = of(VALLEY).position();
        assertTrue(middle > 0.5 && middle <= 1, "recovered: " + middle);
    }

    @Test void theDirectionOfEveryDailyWindowThePricesReach() {
        LongTermCharacter steady = of(STEADY);
        assertTrue(steady.direction() > 1, "up over the whole course: " + steady.direction());
        assertTrue(of(DECAY).direction() < -0.5, "down: " + of(DECAY).direction());
        assertTrue(Math.abs(of(PENDULUM).direction()) < 1);
        for (Timeframe timeframe : List.of(Timeframe.EIGHT_YEARS, Timeframe.FOUR_YEARS, Timeframe.ONE_YEAR, Timeframe.SIX_WEEKS)) {
            assertTrue(steady.direction(timeframe).isPresent(), timeframe.toString());
        }
        assertTrue(steady.direction(Timeframe.THREE_WEEKS).isEmpty(), "an intraday window is not read from daily candles");
        LongTermCharacter young = of(course(3, 0.17, 1, through(0, 1, 3, 2.5)));
        assertTrue(young.direction(Timeframe.FOUR_YEARS).isEmpty(), "the prices do not reach that far back");
        assertTrue(young.direction(Timeframe.TWO_YEARS).isPresent());
        // The recovery after the valley: down over eight years is not the story of the last two.
        assertTrue(of(VALLEY).direction(Timeframe.TWO_YEARS).orElseThrow() > of(VALLEY).direction(Timeframe.EIGHT_YEARS).orElseThrow());
    }

    @Test void aClassThatHeldKeepsHoldingJustPastItsLimit() {
        // A good 30 % below a high of four years ago: short of decay's limit of 35 %, within what is held.
        List<Candle> nearly = course(8, 0.05, 6, through(0, 1, 4, 1.6, 8, 1.06));
        assertTrue(of(nearly).belowHigh() > 0.30 && of(nearly).belowHigh() < 0.35, of(nearly).toString());
        assertFalse(of(nearly).kind() == Kind.DECAY, of(nearly).toString());
        assertEquals(Kind.DECAY, LongTermCharacter.of(nearly, nearly.size(), Kind.DECAY).kind());
        assertEquals(Kind.STEADY_RISE, LongTermCharacter.of(STEADY, STEADY.size(), Kind.DECAY).kind(), "but not against the course");
    }

    @Test void theTrendIsTheRuleOfTheLiveMusic() {
        assertEquals(MarketTonality.of(STEEP, STEEP.size()), of(STEEP).trend());
        assertEquals(MarketTonality.of(DECAY, DECAY.size() - 1), LongTermCharacter.of(DECAY, DECAY.size() - 1).trend());
    }
}
