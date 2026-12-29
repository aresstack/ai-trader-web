package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.reference.PriceZone;
import com.aresstack.aitrader.analysis.sound.LongTermCharacter;
import com.aresstack.aitrader.analysis.sound.Tonality;
import com.aresstack.aitrader.domain.Candle;

import java.util.List;

/**
 * Everything the music knows about the market at one moment: what an {@link EventSource} reads. Only closed
 * candles are analysed; the running price is the one thing that is newer.
 *
 * @param candles       the chart's candles, oldest first
 * @param closed        how many of them are closed
 * @param periodSeconds the length of one candle
 * @param price         the running price
 * @param daily         daily candles of the last years, oldest first; empty when they are not there
 * @param closedDays    how many of them are closed
 * @param patterns      every pattern the recognition finds in the closed candles, formations and candles alike
 * @param zones         supports and resistances from the daily candles
 * @param tonality      the scale of the running trend, which the lead voice plays in
 * @param home          where the price stands against what is usual
 * @param character     the long course of the share; null without daily candles
 * @param volumeRatio   the volume of the last closed candle against the mean of the twenty before; NaN without volume
 */
public record MarketScene(List<Candle> candles, int closed, long periodSeconds, double price, List<Candle> daily,
                          int closedDays, List<PatternMatch> patterns, List<PriceZone> zones, Tonality tonality,
                          Home home, Levels levels, Witnesses witnesses, Manner manner, LongTermCharacter character,
                          double volumeRatio) {
    /** Volume counts as carrying an event from this multiple of the usual on. */
    public static final double CARRIED = 1.5;

    /** Whether the last closed candle traded clearly more than usual; false also where no volume is known. */
    public boolean carried() {
        return volumeRatio >= CARRIED;
    }

    /** The index of the last closed candle; -1 when there is none. */
    public int last() {
        return Math.min(closed, candles.size()) - 1;
    }
}
