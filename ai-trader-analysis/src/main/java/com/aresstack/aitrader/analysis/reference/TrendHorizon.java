package com.aresstack.aitrader.analysis.reference;

import com.aresstack.aitrader.domain.evidence.Situation;

/**
 * The three lengths of time a trend is told for, each with the average the market looks at for it.
 *
 * <p>The rule is the one most investors know and the same for all three: above a rising average of its closes a price goes
 * up, below a falling one it goes down, and anything else is no clear trend.
 */
public enum TrendHorizon {
    /** Four weeks. */
    SHORT("Kurzfristig", "kurz", 20, 5, 10),
    /** Ten weeks. */
    MEDIUM("Mittelfristig", "mittel", 50, 10, 20),
    /** Ten months. */
    LONG("Langfristig", "lang", 200, 20, 60);

    private final String label;
    private final String shortLabel;
    private final int average;
    private final int slope;
    private final int outlook;

    TrendHorizon(String label, String shortLabel, int average, int slope, int outlook) {
        this.label = label;
        this.shortLabel = shortLabel;
        this.average = average;
        this.slope = slope;
        this.outlook = outlook;
    }

    /** As a sentence begins: "Kurzfristig". */
    public String label() {
        return label;
    }

    /** Where little has room: "kurz". */
    public String shortLabel() {
        return shortLabel;
    }

    /** Number of closes in the average. */
    public int average() {
        return average;
    }

    /** The average rises when it is higher than this many trading days ago. */
    public int slope() {
        return slope;
    }

    /** After how many trading days it is looked at what became of such a trend. */
    public int outlook() {
        return outlook;
    }

    /** From this many trading days on the trend is known. */
    public int needed() {
        return average + slope;
    }

    /**
     * The rule for one day.
     *
     * @param before the average {@link #slope} trading days earlier
     */
    static Situation.Trend trend(double close, double average, double before) {
        boolean rising = average > before;
        return close > average && rising ? Situation.Trend.UP : close < average && !rising ? Situation.Trend.DOWN : Situation.Trend.SIDEWAYS;
    }

    /**
     * The trend of every day by its own close and the days before it only.
     *
     * @return per day the ordinal of {@link Situation.Trend}; {@code ANY} (0) while the history is too short to tell
     */
    public byte[] trends(double[] close) {
        byte[] trends = new byte[close.length];
        double[] averages = averages(close, average);
        for (int i = needed() - 1; i < close.length; i++) trends[i] = (byte) trend(close[i], averages[i], averages[i - slope]).ordinal();
        return trends;
    }

    /** Simple average of the last {@code period} values, NaN before there are enough. */
    public static double[] averages(double[] values, int period) {
        double[] averages = new double[values.length];
        double sum = 0;
        for (int i = 0; i < values.length; i++) {
            sum += values[i];
            if (i >= period) sum -= values[i - period];
            averages[i] = i >= period - 1 ? sum / period : Double.NaN;
        }
        return averages;
    }
}
