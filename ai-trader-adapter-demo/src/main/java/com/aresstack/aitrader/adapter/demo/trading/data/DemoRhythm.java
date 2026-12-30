package com.aresstack.aitrader.adapter.demo.trading.data;

/**
 * How the pieces of a day are spread over its session: most of them after the opening and before the close, few at midday,
 * every minute a little more or less than the one before. Now and then somebody is in a hurry for some minutes, and a few
 * times a day one investor buys or sells very many at once.
 */
final class DemoRhythm {
    private static final int HURRIES = 6, BLOCKS = 8;
    private static final int[] RIPPLES = {43, 79, 131};

    private final long seed;
    private final double[] moments = new double[HURRIES + BLOCKS], weights = new double[HURRIES + BLOCKS];
    private final double all;

    DemoRhythm(long seed) {
        this.seed = seed;
        double sum = 1;
        for (int i = 0; i < moments.length; i++) {
            moments[i] = 0.03 + 0.94 * unit(seed, i);
            weights[i] = i < HURRIES ? 0.006 + 0.03 * unit(seed, 100 + i) : 0.008 + 0.016 * unit(seed, 100 + i);
            sum += weights[i];
        }
        all = sum;
    }

    /** The part of the day's pieces that has changed hands when this part of the session is over: 0 at its beginning, 1 at its end. */
    double traded(double part) {
        if (part <= 0) return 0;
        if (part >= 1) return 1;
        double sum = part + 0.6 * Math.sin(2 * Math.PI * part) / (2 * Math.PI);
        // Together the ripples are weaker than the quietest minute, so that no minute gives pieces back.
        for (int i = 0; i < RIPPLES.length; i++) {
            double phase = 2 * Math.PI * unit(seed, 200 + i);
            sum += 0.12 * (Math.sin(2 * Math.PI * RIPPLES[i] * part + phase) - Math.sin(phase)) / (2 * Math.PI * RIPPLES[i]);
        }
        for (int i = 0; i < moments.length; i++) {
            // A block is one moment; a hurry lasts about five minutes of a German session.
            if (i >= HURRIES) sum += part >= moments[i] ? weights[i] : 0;
            else sum += weights[i] * (step(part - moments[i]) - step(-moments[i])) / (step(1 - moments[i]) - step(-moments[i]));
        }
        return sum / all;
    }

    private static double step(double distance) {
        return 1 / (1 + Math.exp(-distance / 0.002));
    }

    /** An invented number from 0 to 1, always the same for the same seed and place. */
    static double unit(long seed, long place) {
        long z = seed + 0x9E3779B97F4A7C15L * (place + 1);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return ((z ^ (z >>> 31)) >>> 11) * 0x1.0p-53;
    }
}
