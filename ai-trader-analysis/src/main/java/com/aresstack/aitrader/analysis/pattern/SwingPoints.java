package com.aresstack.aitrader.analysis.pattern;

import java.util.ArrayList;
import java.util.List;

/**
 * Swing highs and lows: a bar whose high is above (low is below) the given number of bars on
 * each side. A swing exists only once its last right-hand bar has closed; nothing is known
 * about it before that bar, so every user reads {@link Swing#confirmedIndex()}.
 */
public final class SwingPoints {

    /**
     * @param index          bar of the extreme
     * @param confirmedIndex bar whose close completes the swing
     */
    public record Swing(int index, int confirmedIndex, double price, boolean high) {
    }

    private SwingPoints() {
    }

    /** Bars with {@code strength} strictly lower highs on each side, oldest first. */
    public static List<Swing> highs(double[] high, int strength) {
        return find(high, strength, true);
    }

    /** Bars with {@code strength} strictly higher lows on each side, oldest first. */
    public static List<Swing> lows(double[] low, int strength) {
        return find(low, strength, false);
    }

    private static List<Swing> find(double[] values, int strength, boolean high) {
        List<Swing> swings = new ArrayList<>();
        if (strength < 1) return swings;
        for (int i = strength; i + strength < values.length; i++) {
            boolean extreme = true;
            for (int k = 1; k <= strength && extreme; k++) {
                extreme = high ? values[i] > values[i - k] && values[i] > values[i + k]
                        : values[i] < values[i - k] && values[i] < values[i + k];
            }
            if (extreme) swings.add(new Swing(i, i + strength, values[i], high));
        }
        return swings;
    }

    /** The latest swing confirmed at or before {@code index}; {@code null} when none is known yet. */
    public static Swing lastConfirmed(List<Swing> swings, int index) {
        Swing match = null;
        for (Swing swing : swings) {
            if (swing.confirmedIndex() <= index) match = swing;
            else break;
        }
        return match;
    }
}
