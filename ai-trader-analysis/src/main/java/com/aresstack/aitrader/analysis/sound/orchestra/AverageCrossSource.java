package com.aresstack.aitrader.analysis.sound.orchestra;

import java.util.ArrayList;
import java.util.List;

/**
 * The average of 50 days crosses that of 200: an event of the trend witness on the level of days, said on
 * the day after it happened. It changes no key; the scale keeps following the one trend rule of the music.
 */
final class AverageCrossSource implements EventSource {
    private String said;

    @Override public String id() {
        return "cross";
    }

    @Override public String text() {
        return "Durchschnitt 50 kreuzt Durchschnitt 200 (tiefe Flöte)";
    }

    @Override public void reset() {
        said = null;
    }

    @Override public List<MarketEvent> next(MarketScene scene) {
        double[] closes = Series.closes(scene.daily(), scene.closedDays(), 260);
        int last = closes.length - 1;
        if (last < 200) return List.of();
        double now = average(closes, last, 50) - average(closes, last, 200);
        double before = average(closes, last - 1, 50) - average(closes, last - 1, 200);
        if (now == 0 || before == 0 || Math.signum(now) == Math.signum(before)) return List.of();
        String key = "cross:" + (now > 0 ? "golden" : "death") + "@" + scene.daily().get(Math.min(scene.closedDays(), scene.daily().size()) - 1).time();
        if (key.equals(said)) return List.of();
        said = key;
        int[] steps = now > 0 ? new int[]{0, 2, 4} : new int[]{4, 2, 0};
        List<Tone> tones = new ArrayList<>();
        for (int i = 0; i < steps.length; i++) {
            tones.add(new Tone(Track.WITNESS, i * 350, Voicing.pitch(scene.tonality(), steps[i], 60), 72, i == 2 ? 600 : 350));
        }
        return List.of(new MarketEvent(key, now > 0 ? Direction.UP : Direction.DOWN, 65, new Sentence("average cross", tones), false));
    }

    private static double average(double[] closes, int end, int period) {
        double sum = 0;
        for (int i = end - period + 1; i <= end; i++) sum += closes[i];
        return sum / period;
    }
}
