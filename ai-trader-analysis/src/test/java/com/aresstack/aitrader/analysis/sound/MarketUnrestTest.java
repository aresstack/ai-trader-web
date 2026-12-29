package com.aresstack.aitrader.analysis.sound;

import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The fluctuation the background lets be heard comes from the prices alone and is measured against the price. */
class MarketUnrestTest {
    private static List<Candle> zigzag(double start, double share, int count) {
        List<Candle> candles = new ArrayList<>();
        double price = start;
        for (int i = 0; i < count; i++) {
            double open = price;
            price = start * (1 + (i % 2 == 0 ? share : 0));
            BigDecimal o = BigDecimal.valueOf(open), c = BigDecimal.valueOf(price);
            candles.add(new Candle(Instant.ofEpochSecond(60L * i), o, o.max(c), o.min(c), c, 0L));
        }
        return candles;
    }

    @Test void aStillMarketIsSilentAndARestlessOneIsNot() {
        assertEquals(0, MarketUnrest.of(zigzag(26400, 0.0001, 20), 20, 60, 0), "five hundredths of 0.12 % a minute");
        double some = MarketUnrest.of(zigzag(26400, 0.0004, 20), 20, 60, 0);
        double much = MarketUnrest.of(zigzag(26400, 0.004, 20), 20, 60, 0);
        assertTrue(some > 0.2 && some < 0.9, "noticeable: " + some);
        assertEquals(1, much, "fully restless");
    }

    @Test void theSameMoveCountsTheSameAtEveryPriceAndWithoutVolume() {
        assertEquals(MarketUnrest.of(zigzag(26400, 0.0004, 20), 20, 60, 0), MarketUnrest.of(zigzag(12, 0.0004, 20), 20, 60, 0), 1e-9);
    }

    @Test void theRunningPriceCountsAtOnce() {
        List<Candle> still = zigzag(26400, 0.00001, 20);
        assertEquals(0, MarketUnrest.of(still, 20, 60, 26400));
        assertTrue(MarketUnrest.of(still, 20, 60, 26400 * 1.004) > 0.3, "a jump inside the running candle is heard before it closes");
    }

    @Test void longerCandlesAreBroughtToOneMinute() {
        double minute = MarketUnrest.of(zigzag(26400, 0.0004, 20), 20, 60, 0);
        double quarterHour = MarketUnrest.of(zigzag(26400, 0.0004 * Math.sqrt(15), 20), 20, 900, 0);
        assertEquals(minute, quarterHour, 1e-2);
    }

    @Test void tooFewCandlesSayNothing() {
        assertEquals(0, MarketUnrest.of(List.of(), 0, 60, 26400));
        assertEquals(0, MarketUnrest.of(zigzag(26400, 0.004, 2), 2, 60, 0));
    }
}
