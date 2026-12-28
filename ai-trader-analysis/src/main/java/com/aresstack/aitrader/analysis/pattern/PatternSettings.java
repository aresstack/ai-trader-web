package com.aresstack.aitrader.analysis.pattern;

/**
 * Every tolerance of the recognition in one place. The defaults are our own choices, documented
 * in docs/analysis/mustererkennung.md; they are deliberately not user-specific.
 *
 * <p>Candles: sizes are compared with the average of the {@code averagePeriod} candles before
 * the pattern, so the same rule works for a share at 3 € and an index at 20,000 points.
 *
 * @param averagePeriod     candles the average body and range are taken from
 * @param longBody          a body is long from this multiple of the average body
 * @param shortBody         a body is short up to this multiple of the average body
 * @param dojiBody          a body is a doji up to this share of the average range
 * @param shortShadow       a shadow is negligible up to this share of the candle's own range
 * @param longShadowShare   long upper/lower shadow: this share of the candle's range
 * @param equalRange        two prices are equal within this share of the average range
 * @param trendPeriod       candles looked back for the trend before a reversal pattern
 * @param trendMove         the close must have moved this multiple of the average range to count as a trend
 * @param swingStrength     candles on each side of a swing point of a formation
 * @param atrPeriod         candles of the average range used as the formation's unit
 * @param minHeightAtr      least height of a formation in average ranges
 * @param levelTolerance    two tops/bottoms are level within this share of the formation's height
 * @param flatSlope         a border is flat when it moves less than this share of the height over the formation
 * @param maxFormationBars  widest formation in candles
 * @param followBars        least number of candles a formation is followed after it is known
 * @param poleAtr           least length of a flag pole in average ranges
 * @param poleMaxBars       longest flag pole in candles
 * @param flagRetrace       a flag or pennant gives back at most this share of the pole
 * @param cupMinBars        narrowest cup in candles
 * @param handleRetrace     a handle gives back at most this share of the cup's depth
 * @param trendStrength     candles on each side of a swing point of the trend detection
 */
public record PatternSettings(int averagePeriod, double longBody, double shortBody, double dojiBody, double shortShadow,
                              double longShadowShare, double equalRange, int trendPeriod, double trendMove,
                              int swingStrength, int atrPeriod, double minHeightAtr, double levelTolerance,
                              double flatSlope, int maxFormationBars, int followBars, double poleAtr, int poleMaxBars,
                              double flagRetrace, int cupMinBars, double handleRetrace, int trendStrength) {

    public static PatternSettings defaults() {
        return new PatternSettings(10, 1.0, 0.5, 0.1, 0.1, 0.7, 0.05, 5, 1.0,
                3, 14, 2.0, 0.2, 0.15, 150, 30, 4.0, 20, 0.5, 20, 0.5, 5);
    }

    public PatternSettings withSwingStrength(int value) {
        return new PatternSettings(averagePeriod, longBody, shortBody, dojiBody, shortShadow, longShadowShare, equalRange,
                trendPeriod, trendMove, value, atrPeriod, minHeightAtr, levelTolerance, flatSlope, maxFormationBars,
                followBars, poleAtr, poleMaxBars, flagRetrace, cupMinBars, handleRetrace, trendStrength);
    }
}
