package com.aresstack.aitrader.domain.pullback;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Where a fallen price stands: still falling or turned, and between which marks.
 *
 * @param turn           whether the fall goes on
 * @param low            lowest price since the fall began
 * @param lowDay         day of that low
 * @param sessionsSince  trading days since that low; 0 when it is today's
 * @param previousHigh   high of the last finished trading day; a close above it is the first sign of a turn
 * @param average200     average close of 200 trading days; null when the stock is too young
 * @param average50      average close of 50 trading days; null when the stock is too young
 * @param support        a price at which earlier falls ended, below or just at the current one; null when none is near
 * @param supportDays    how many earlier lows lie there
 * @param range          average daily range of the last 14 trading days
 * @param volumeRatio    volume of the worst day against the usual one; null when the volume is unknown
 */
public record PullbackTrend(Turn turn, double low, LocalDate lowDay, int sessionsSince, double previousHigh, Double average200, Double average50,
                            Double support, int supportDays, double range, Double volumeRatio) {
    /** The difference between a pullback and a falling knife. */
    public enum Turn {
        /** New lows until the end. */
        FALLING("fällt noch"),
        /** No new low for some days or a close far above it, but nothing that speaks of a turn yet. */
        STEADYING("fängt sich"),
        /** A close above the high of the day before, after the low. */
        TURNED("hat gedreht");

        private final String label;

        Turn(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public PullbackTrend {
        Objects.requireNonNull(turn, "turn");
        Objects.requireNonNull(lowDay, "lowDay");
    }

    /** Distance of a price to the 200-day average in percent; null when there is none. */
    public Double distance200(double price) {
        return average200 == null || average200 == 0 ? null : (price / average200 - 1) * 100;
    }
}
