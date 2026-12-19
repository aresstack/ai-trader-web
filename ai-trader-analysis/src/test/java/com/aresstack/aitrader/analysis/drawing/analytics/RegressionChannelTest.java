package com.aresstack.aitrader.analysis.drawing.analytics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RegressionChannelTest {
    private static final double[] CLOSES = {10, 12, 11, 13, 15, 14, 16};

    @Test void exactLineHasNoWidth() {
        RegressionChannel channel = RegressionChannel.fit(0, 4, 5, i -> 3 + 2 * i).orElseThrow();
        assertEquals(3, channel.intercept(), 1e-9);
        assertEquals(2, channel.slope(), 1e-9);
        assertEquals(0, channel.maxDeviation(), 1e-9);
        assertEquals(11, channel.valueAt(4), 1e-9);
    }

    @Test void fitsLeastSquaresAndEnclosesEveryClose() {
        RegressionChannel channel = RegressionChannel.fit(6, 0, CLOSES.length, i -> CLOSES[i]).orElseThrow();
        assertEquals(0, channel.fromX());
        assertEquals(6, channel.toX());
        // x̄ = 3, ȳ = 13, Σ(x-x̄)(y-ȳ) = 26, Σ(x-x̄)² = 28
        assertEquals(26.0 / 28, channel.slope(), 1e-9);
        assertEquals(13 - 3 * 26.0 / 28, channel.intercept(), 1e-9);
        for (int i = 0; i < CLOSES.length; i++) {
            assertTrue(CLOSES[i] <= channel.upperAt(i, RegressionChannel.Width.MAX_DEVIATION) + 1e-9);
            assertTrue(CLOSES[i] >= channel.lowerAt(i, RegressionChannel.Width.MAX_DEVIATION) - 1e-9);
        }
        assertTrue(channel.maxDeviation() > channel.stdDeviation());
        assertEquals(2 * channel.stdDeviation(), channel.offset(RegressionChannel.Width.TWO_SIGMA), 1e-12);
    }

    @Test void clampsTheRangeAndSkipsGaps() {
        double[] withGap = {1, Double.NaN, 3, 4};
        RegressionChannel channel = RegressionChannel.fit(-5, 99, withGap.length, i -> withGap[i]).orElseThrow();
        assertEquals(0, channel.fromX());
        assertEquals(3, channel.toX());
        assertEquals(1, channel.slope(), 1e-9);
        assertTrue(RegressionChannel.fit(2, 2, 4, i -> 1).isEmpty(), "a single sample is no channel");
        assertTrue(RegressionChannel.fit(0, 1, 1, i -> 1).isEmpty());
    }
}
