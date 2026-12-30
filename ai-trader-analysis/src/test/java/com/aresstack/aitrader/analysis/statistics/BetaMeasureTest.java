package com.aresstack.aitrader.analysis.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.domain.statistics.MarketBeta;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BetaMeasureTest {
    private static final double[] MARKET = Days.noise(1, 400, 0.01);

    private static PriceHistory market() {
        return Days.history("DEMOIX", "Demo-Index", 0, Days.closes(400, day -> MARKET[day]));
    }

    @Test void aShareThatMovesTwiceAsMuchHasTwoThirdsOfTheWayFromOneToTwo() {
        MarketBeta beta = BetaMeasure.of(Days.history("DEMO", Days.closes(400, day -> 2 * MARKET[day])), market()).orElseThrow();
        assertEquals(0.33 + 0.67 * 2, beta.beta(), 1e-9);
        assertEquals(1, beta.correlation(), 1e-9);
        assertEquals(250, beta.sessions());
        assertEquals("Demo-Index", beta.index());
        assertEquals(Days.day(399), beta.asOf());
        assertEquals(-3.34, beta.expected(-2), 1e-9);
    }

    @Test void onlyTheLastYearCounts() {
        double[] closes = Days.closes(400, day -> day < 150 ? 5 * MARKET[day] : MARKET[day]);
        assertEquals(1, BetaMeasure.of(Days.history("DEMO", closes), market()).orElseThrow().beta(), 1e-9);
    }

    @Test void betaStaysBetweenZeroAndThree() {
        assertEquals(0, BetaMeasure.of(Days.history("DEMO", Days.closes(400, day -> -2 * MARKET[day])), market()).orElseThrow().beta(), 1e-9);
        assertEquals(3, BetaMeasure.of(Days.history("DEMO", Days.closes(400, day -> 5 * MARKET[day])), market()).orElseThrow().beta(), 1e-9);
    }

    @Test void oneJumpCountsWithTenPercentAtMost() {
        double[] own = Days.noise(2, 400, 0.01);
        double[] jump = own.clone();
        jump[390] = 0.6;
        double[] tenPercent = own.clone();
        tenPercent[390] = 0.1;
        assertEquals(BetaMeasure.of(Days.history("DEMO", Days.closes(400, day -> tenPercent[day])), market()).orElseThrow().beta(),
                BetaMeasure.of(Days.history("DEMO", Days.closes(400, day -> jump[day])), market()).orElseThrow().beta(), 1e-9);
    }

    @Test void aShareWithALifeOfItsOwnHardlyCorrelates() {
        double[] own = Days.noise(3, 400, 0.02);
        MarketBeta beta = BetaMeasure.of(Days.history("DEMO", Days.closes(400, day -> own[day])), market()).orElseThrow();
        assertTrue(Math.abs(beta.correlation()) < 0.2, beta.toString());
    }

    @Test void daysOnlyOneOfTheTwoWasTradedOnDoNotShiftTheOthers() {
        // The index has no day 380; its next change spans two days, and so does what the share is compared with.
        double[] index = Days.closes(400, day -> MARKET[day]);
        var bars = Days.bars(0, index);
        bars.remove(380);
        PriceHistory holiday = PriceHistory.of("DEMOIX", "Demo-Index", com.aresstack.aitrader.domain.evidence.Situation.Market.US, bars,
                java.time.LocalDate.MAX, java.util.List.of());
        MarketBeta beta = BetaMeasure.of(Days.history("DEMO", index), holiday).orElseThrow();
        assertEquals(249, beta.sessions());
        assertEquals(1, beta.beta(), 0.05);
    }

    @Test void tooFewCommonDaysGiveNoBeta() {
        assertTrue(BetaMeasure.of(Days.history("DEMO", Days.closes(60, day -> MARKET[day])), market()).isEmpty());
        assertEquals(60, BetaMeasure.of(Days.history("DEMO", Days.closes(61, day -> MARKET[day])), market()).orElseThrow().sessions());
        assertTrue(BetaMeasure.of(Days.history("DEMO", Days.closes(400, day -> MARKET[day])), Days.history("DEMOIX", Days.closes(400, day -> 0))).isEmpty());
    }
}
