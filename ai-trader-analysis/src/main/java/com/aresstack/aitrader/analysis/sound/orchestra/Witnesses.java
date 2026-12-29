package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.sound.Tonality;
import com.aresstack.aitrader.domain.Candle;

import java.util.ArrayList;
import java.util.List;

/**
 * What the indicators of the chart's closed candles say, one figure per group, because indicators of the
 * same group repeat one another: the trend group (averages, MACD, Supertrend), the momentum group (RSI,
 * stochastic, Williams %R) and the directed volume (OBV). Real confirmation exists only across groups.
 *
 * @param volume the direction the traded volume went with over the last candles; NONE also where there is no volume
 */
public record Witnesses(Direction trend, Direction momentum, Direction volume) {
    public static final Witnesses SILENT = new Witnesses(Direction.NONE, Direction.NONE, Direction.NONE);
    /** The volume counts as directed when this share more of it went one way than the other. */
    static final double VOLUME_DIRECTED = 0.2;
    static final int VOLUME_CANDLES = 20;

    public static Witnesses of(List<Candle> candles, int closed) {
        double[] closes = Series.closes(candles, closed, 200);
        double with = 0, all = 0;
        int size = Math.min(closed, candles.size());
        for (int i = Math.max(1, size - VOLUME_CANDLES); i < size; i++) {
            Candle candle = candles.get(i), before = candles.get(i - 1);
            if (candle.volume() == null || candle.close() == null || before.close() == null) continue;
            double volume = candle.volume().doubleValue();
            all += volume;
            with += volume * Integer.signum(candle.close().compareTo(before.close()));
        }
        Direction volume = all > 0 && size > VOLUME_CANDLES ? Direction.of(with / all, VOLUME_DIRECTED) : Direction.NONE;
        return new Witnesses(Series.trend(closes), Series.momentum(closes), volume);
    }

    /**
     * The answers of trend and momentum, one after the other: each plays two notes in its own direction, the
     * trend lower, the momentum higher. After an event that points the same way this is motion with it, after
     * one that points the other way motion against it. A witness without a direction says nothing.
     */
    public Sentence answer(Tonality tonality) {
        List<Tone> tones = new ArrayList<>();
        int at = pair(tones, 0, trend, tonality, 60);
        pair(tones, at, momentum, tonality, 72);
        return new Sentence("witnesses", tones);
    }

    static int pair(List<Tone> tones, int at, Direction direction, Tonality tonality, int centre) {
        if (direction == Direction.NONE) return at;
        int from = direction == Direction.UP ? 3 : 4, to = direction == Direction.UP ? 4 : 3;
        tones.add(new Tone(Track.WITNESS, at, Voicing.pitch(tonality, from, centre), 70, 300));
        tones.add(new Tone(Track.WITNESS, at + 300, Voicing.pitch(tonality, to, centre), 70, 400));
        return at + 700 + Voicing.PAUSE;
    }
}
