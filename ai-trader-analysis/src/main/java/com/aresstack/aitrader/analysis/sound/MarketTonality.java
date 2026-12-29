package com.aresstack.aitrader.analysis.sound;

import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.domain.Candle;

import java.util.EnumSet;
import java.util.List;

/**
 * Which scale the closed candles ask for: the trend the pattern recognition sees as still running decides,
 * an uptrend major, a downtrend minor, anything else neutral. A trend is recognised only some candles after
 * it began; the music changes its scale no earlier than that.
 */
public final class MarketTonality {
    private static final PatternRegistry REGISTRY = PatternRegistry.standard();

    private MarketTonality() {
    }

    /**
     * @param candles the chart's candles, oldest first
     * @param closed  how many of them are closed; the running candle is not read
     */
    public static Tonality of(List<Candle> candles, int closed) {
        return of(PatternSeries.of(candles, closed));
    }

    /** As {@link #of(List, int)}, for candles that are all closed. */
    public static Tonality of(PatternSeries series) {
        PatternMatch running = null;
        for (PatternMatch match : REGISTRY.detect(series, EnumSet.of(PatternKind.AUTO_TREND))) {
            if (match.status() == PatternMatch.Status.FORMING && (running == null || match.knownIndex() >= running.knownIndex())) {
                running = match;
            }
        }
        if (running == null) return Tonality.NEUTRAL;
        return running.direction() == PatternDirection.BULLISH ? Tonality.MAJOR
                : running.direction() == PatternDirection.BEARISH ? Tonality.MINOR : Tonality.NEUTRAL;
    }

    /** The mean high-to-low range of the last closed candles that have one; 0 when there is none. */
    public static double usualRange(List<Candle> candles, int closed) {
        double sum = 0;
        int count = 0;
        for (int i = Math.min(closed, candles.size()) - 1; i >= 0 && count < 20; i--) {
            Candle candle = candles.get(i);
            if (candle.high() == null || candle.low() == null) continue;
            double range = candle.high().doubleValue() - candle.low().doubleValue();
            if (range > 0) {
                sum += range;
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }
}
