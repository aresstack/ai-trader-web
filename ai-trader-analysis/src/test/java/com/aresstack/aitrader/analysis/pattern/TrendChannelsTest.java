package com.aresstack.aitrader.analysis.pattern;

import com.aresstack.aitrader.analysis.pattern.PatternMatch.LineRole;
import com.aresstack.aitrader.analysis.pattern.PatternMatch.Status;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;

import static com.aresstack.aitrader.analysis.pattern.PatternFixtures.path;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrendChannelsTest {
    private static List<PatternMatch> trends(PatternSeries series) {
        return new TrendChannels().detect(series, EnumSet.of(PatternKind.AUTO_TREND), PatternSettings.defaults());
    }

    /** Higher highs and higher lows, then lower highs and lower lows. */
    private static final PatternSeries UP_THEN_DOWN = path(100, 8, 106, 6, 103, 8, 110, 6, 107, 8, 115, 6, 112, 8, 120, 6, 117,
            10, 105, 8, 108, 8, 98, 6, 101, 8, 92);

    @Test void higherHighsAndLowsAreAnUptrendUntilTheSequenceBreaks() {
        List<PatternMatch> found = trends(UP_THEN_DOWN);
        assertEquals(2, found.size(), found.toString());
        PatternMatch up = found.get(0);
        PatternMatch down = found.get(1);
        assertEquals(PatternDirection.BULLISH, up.direction());
        assertEquals(Status.EXPIRED, up.status());
        assertEquals(PatternDirection.BEARISH, down.direction());
        assertEquals(Status.FORMING, down.status());
        assertEquals(UP_THEN_DOWN.size() - 1, down.endIndex());
        // The uptrend ends at the close that broke the sequence; the downtrend needs a lower high and a lower low after that.
        assertTrue(up.resolvedIndex() > up.knownIndex() && up.resolvedIndex() <= down.knownIndex());
    }

    @Test void theChannelRisesInAnUptrendAndHoldsEveryCandleOfThePhase() {
        PatternMatch up = trends(UP_THEN_DOWN).get(0);
        PatternMatch.Line upper = up.lines().get(0), middle = up.lines().get(1), lower = up.lines().get(2);
        assertEquals(LineRole.MIDDLE, middle.role());
        assertTrue(middle.slope() > 0);
        assertEquals(upper.slope(), lower.slope(), 1e-9);
        for (int i = up.startIndex(); i <= up.endIndex(); i++) {
            assertTrue(UP_THEN_DOWN.high(i) <= upper.at(i) + 1e-9 && UP_THEN_DOWN.low(i) >= lower.at(i) - 1e-9, "candle " + i);
        }
    }

    @Test void aTrendIsKnownOnlyOnceTheSwingThatShowsItIsConfirmed() {
        PatternMatch up = trends(UP_THEN_DOWN).get(0);
        assertTrue(trends(UP_THEN_DOWN.prefix(up.knownIndex())).isEmpty());
        PatternMatch early = trends(UP_THEN_DOWN.prefix(up.knownIndex() + 1)).get(0);
        assertEquals(Status.FORMING, early.status());
        assertEquals(up.startIndex(), early.startIndex());
    }

    @Test void aRangeWithoutDirectionIsNoTrend() {
        assertTrue(trends(path(100, 8, 106, 8, 100, 8, 106.2, 8, 99.8, 8, 106, 8, 100.1, 8, 105.9)).isEmpty());
        assertTrue(trends(path(100, 60, 100)).isEmpty());
    }

    @Test void aCloseBelowTheLastSwingLowEndsAnUptrendAtOnce() {
        PatternSeries series = path(100, 8, 106, 6, 103, 8, 110, 6, 107, 8, 115, 6, 112, 8, 120, 12, 100);
        PatternMatch up = trends(series).get(0);
        assertEquals(Status.EXPIRED, up.status());
        int end = up.resolvedIndex();
        // 112 was the last swing low: the first close below it ends the trend, no later swing is needed.
        assertTrue(series.close(end) < 111.9 && series.close(end - 1) >= 111.9, "ended at " + end + " close " + series.close(end));
    }

    @Test void aSwingConfirmedAfterTheBreakStartsNoNewTrend() {
        // The fall is so fast that the last swing high is confirmed only after price closed far below the last swing low.
        PatternSeries series = path(100, 8, 106, 6, 103, 8, 110, 6, 107, 8, 115, 6, 112, 8, 120, 5, 100);
        List<PatternMatch> found = trends(series);
        assertEquals(1, found.size(), found.toString());
        assertEquals(Status.EXPIRED, found.get(0).status());
    }
}
