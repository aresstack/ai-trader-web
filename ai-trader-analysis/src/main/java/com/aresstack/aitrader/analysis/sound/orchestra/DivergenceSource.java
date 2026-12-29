package com.aresstack.aitrader.analysis.sound.orchestra;

import java.util.ArrayList;
import java.util.List;

/**
 * Price and momentum part ways: the price makes a higher high while the RSI makes a lower one, or a lower
 * low against a higher one. Nobody sees this in one line of the chart; it is a relation between two. Two
 * flute voices say it at once in contrary motion: the lower one goes the way of the price, the higher one
 * the way of the momentum.
 */
final class DivergenceSource implements EventSource {
    /** A turning point is the extreme of this many closes on each side. */
    static final int WING = 3;
    /** The turning point before is looked for this many candles back. */
    static final int BACK = 40;
    /** The RSI must differ by at least this much to count as going the other way. */
    static final double APART = 2;

    private String said;

    @Override public String id() {
        return "divergence";
    }

    @Override public String text() {
        return "Kurs und Momentum laufen auseinander (zwei Flöten gegeneinander)";
    }

    @Override public void reset() {
        said = null;
    }

    @Override public List<MarketEvent> next(MarketScene scene) {
        double[] closes = Series.closes(scene.candles(), scene.closed(), 200);
        int newest = closes.length - 1 - WING;
        if (newest < 20 + WING) return List.of();
        double[] rsi = Series.rsi(closes, 14);
        for (int sign : new int[]{1, -1}) {
            if (!turn(closes, newest, sign)) continue;
            for (int earlier = newest - WING - 1; earlier >= Math.max(15 + WING, newest - BACK); earlier--) {
                if (!turn(closes, earlier, sign)) continue;
                boolean further = sign * (closes[newest] - closes[earlier]) > 0;
                boolean weaker = sign * (rsi[newest] - rsi[earlier]) < -APART;
                if (further && weaker) {
                    // The candle that confirmed the turning point names the event, so that it is said once.
                    String key = "divergence:" + sign + "@" + scene.candles().get(scene.last()).time();
                    if (key.equals(said)) return List.of();
                    said = key;
                    Direction price = sign > 0 ? Direction.UP : Direction.DOWN;
                    List<Tone> tones = new ArrayList<>();
                    Witnesses.pair(tones, 0, price, scene.tonality(), 60);
                    Witnesses.pair(tones, 0, sign > 0 ? Direction.DOWN : Direction.UP, scene.tonality(), 72);
                    return List.of(new MarketEvent(key, price, 45, new Sentence("divergence", tones), false));
                }
                break;
            }
        }
        return List.of();
    }

    /** Whether the close at the index is higher (sign 1) or lower (sign -1) than its neighbours on both sides. */
    private static boolean turn(double[] closes, int index, int sign) {
        for (int i = index - WING; i <= index + WING; i++) {
            if (i != index && sign * (closes[i] - closes[index]) >= 0) return false;
        }
        return true;
    }
}
