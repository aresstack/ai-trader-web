package com.aresstack.aitrader.analysis.sound.orchestra;

import java.util.Arrays;

/**
 * Where a price stands against what is usual for its instrument. Usual is the corridor the closing prices
 * have been running in: a straight line through their logarithms with a width from their own scatter. Calm
 * means running as before; it says nothing about safe or rising.
 *
 * @param state     at home, away, on old ground or floating
 * @param deviation how far the price lies from the corridor's middle, in half widths; beyond 1 either way it is outside
 */
public record Home(State state, double deviation) {
    /** What is not known cannot be heard. */
    public static final Home UNKNOWN = new Home(State.UNKNOWN, 0);

    public enum State {
        /** Inside the corridor that holds. */
        HOME("im üblichen Lauf"),
        /** The corridor holds, the price is outside it. */
        AWAY("außerhalb des üblichen Laufs"),
        /** The corridor no longer holds, but the market traded here for a long time before. */
        OLD_GROUND("auf altem Boden"),
        /** No corridor that holds, and nothing the market knows here. */
        FLOATING("ohne Boden"),
        /** Too few prices to tell. */
        UNKNOWN("");

        private final String text;

        State(String text) {
            this.text = text;
        }

        /** In words for the user. */
        public String text() {
            return text;
        }
    }

    /**
     * The corridor of a series of closing prices.
     *
     * <p>New prices are checked against it before they may change it: the newest {@value #HELD_BACK} closes do
     * not shape the line. When nearly all of them lie outside on the same side the corridor no longer holds;
     * it forms anew once the prices have run there for a while. The line is the median of all slopes
     * (Theil-Sen), the width comes from the median deviation, so that a single spike moves neither.
     *
     * @param holds     whether the newest closes still run in it
     * @param middle    the logarithm of its middle at the price of now
     * @param halfWidth half its width, in logarithms
     * @param ground    the logarithms of all closes, sorted: where the market has traded
     */
    public record Corridor(boolean holds, double middle, double halfWidth, double[] ground) {
        /** So many closes at least. */
        static final int FEWEST = 40;
        /** The line runs through this many closes at most. */
        static final int WINDOW = 120;
        /** The newest closes that are checked against the line instead of shaping it. */
        static final int HELD_BACK = 10;
        /** So many of them outside on one side, and the corridor no longer holds. */
        static final int BROKEN_BY = 8;
        /** Half the width in median deviations, and its least value: four tenths of a per cent. */
        static final double WIDTH = 3.0;
        static final double NARROWEST = 0.004;
        /** Old ground: at least this share of all closes lay as near to the price as the corridor is wide. */
        static final double DWELL = 0.12;

        /** @param closes closing prices of closed candles, oldest first; null with fewer than {@value #FEWEST} */
        public static Corridor of(double[] closes) {
            int n = closes == null ? 0 : closes.length;
            if (n < FEWEST) return null;
            int end = n - HELD_BACK, start = Math.max(0, end - WINDOW), count = end - start;
            double[] logs = new double[n];
            for (int i = 0; i < n; i++) logs[i] = Math.log(closes[i]);
            double[] slopes = new double[count * (count - 1) / 2];
            int at = 0;
            for (int i = start; i < end; i++) for (int j = i + 1; j < end; j++) slopes[at++] = (logs[j] - logs[i]) / (j - i);
            double slope = median(slopes);
            double[] rest = new double[count];
            for (int i = 0; i < count; i++) rest[i] = logs[start + i] - slope * i;
            double base = median(rest);
            for (int i = 0; i < count; i++) rest[i] = Math.abs(rest[i] - base);
            double halfWidth = Math.max(NARROWEST, WIDTH * 1.4826 * median(rest));
            int above = 0, below = 0;
            for (int i = end; i < n; i++) {
                double off = logs[i] - (base + slope * (i - start));
                if (off > halfWidth) above++;
                else if (off < -halfWidth) below++;
            }
            double[] ground = logs.clone();
            Arrays.sort(ground);
            return new Corridor(Math.max(above, below) < BROKEN_BY, base + slope * (n - start), halfWidth, ground);
        }

        /** Where a price stands against the corridor. */
        public Home at(double price) {
            if (!(price > 0)) return UNKNOWN;
            double log = Math.log(price), deviation = (log - middle) / halfWidth;
            if (holds) return new Home(Math.abs(deviation) <= 1 ? State.HOME : State.AWAY, deviation);
            int near = 0;
            for (double value : ground) {
                if (value > log + halfWidth) break;
                if (value >= log - halfWidth) near++;
            }
            return new Home(near >= DWELL * ground.length ? State.OLD_GROUND : State.FLOATING, deviation);
        }

        private static double median(double[] values) {
            double[] sorted = values.clone();
            Arrays.sort(sorted);
            int middle = sorted.length / 2;
            return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
        }
    }
}
