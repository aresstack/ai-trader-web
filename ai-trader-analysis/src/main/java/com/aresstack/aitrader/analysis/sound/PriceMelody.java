package com.aresstack.aitrader.analysis.sound;

/**
 * Turns the running price into a melody, one price at a time and without looking ahead: the price picks the
 * note, a fixed number of points per scale step. A note changes only when the price reaches another step,
 * and it has to go a little past the border first, so that a price sitting on a border does not trill.
 *
 * <p>With every new candle the melody starts again in the middle register, on the note name it was on, and
 * the points per step are set anew from the usual range of a candle; within a candle they stay the same. The
 * caller lets the old note go and marks the new candle; the melody itself comes back with the next real step.
 *
 * <p>Not thread-safe: one caller feeds it.
 */
public final class PriceMelody {
    private static final int UNREST_WINDOW = 20;
    /** The melody stays between these notes: three octaves below the middle register, two above. */
    static final int LOWEST = 36, HIGHEST = 96;

    private final SoundProfile profile;
    private final double[] moves = new double[UNREST_WINDOW];
    private int moveCount;
    private int moveNext;
    private boolean started;
    private long candle;
    private double anchor;
    private int base;
    private int step;
    private double pointsPerStep;
    private double last;
    private Tonality sounding;

    public PriceMelody(SoundProfile profile) {
        this.profile = profile;
    }

    /**
     * What to play for one price.
     *
     * @param strike    whether a melody note is struck now
     * @param pitch     the note the melody is on
     * @param jump      how many steps that note is away from the one before
     * @param newCandle whether a new candle began with this price: the held note ends and the mark sounds
     * @param unrest    how restless the last prices were, 0 (quiet) to 1
     * @param tonality  the scale in use
     */
    public record Tone(boolean strike, int pitch, int jump, boolean newCandle, double unrest, Tonality tonality) {
    }

    /**
     * The next price.
     *
     * @param price      the price, greater than 0
     * @param candle     a number that changes when a new candle begins
     * @param usualRange the usual high-to-low range of a candle of this instrument; 0 or less when unknown
     * @param tonality   the scale the trend asks for
     */
    public Tone next(double price, long candle, double usualRange, Tonality tonality) {
        boolean first = !started;
        boolean newCandle = started && candle != this.candle;
        if (first || newCandle) {
            // Back to the middle by whole octaves: the note name carries on, only the register changes.
            base = first ? 0 : Math.floorMod(step + 2, 5) - 2;
            step = base;
            anchor = price;
            this.candle = candle;
            // Without a usual range a step is two hundredths of a per cent of the price.
            pointsPerStep = usualRange > 0 ? usualRange / profile.stepsPerRange() : price * 0.0002;
        }
        if (started) remember(Math.abs(price - last));
        last = price;
        started = true;

        double exact = base + (price - anchor) / pointsPerStep;
        int reached = step;
        while (exact > reached + 0.5 + profile.hysteresis()) reached++;
        while (exact < reached - 0.5 - profile.hysteresis()) reached--;
        int jump = Math.abs(reached - step);
        step = reached;
        // A run that would leave the keyboard carries on two octaves back inside: the note name stays, and a
        // falling price still falls from there.
        while (profile.pitch(step, tonality) > HIGHEST) {
            step -= 10;
            base -= 10;
        }
        while (profile.pitch(step, tonality) < LOWEST) {
            step += 10;
            base += 10;
        }
        // A new candle strikes nothing by itself; a change of scale re-strikes only a note that changes with it.
        boolean changedScale = sounding != null && tonality != sounding
                && profile.pitch(step, tonality) != profile.pitch(step, sounding);
        boolean strike = first || jump > 0 || (changedScale && !newCandle);
        if (strike) sounding = tonality;
        if (newCandle && !strike) sounding = null;
        return new Tone(strike, profile.pitch(step, tonality), jump, newCandle, unrest(), tonality);
    }

    /** Points per scale step in the running candle; 0 before the first price. */
    public double pointsPerStep() {
        return pointsPerStep;
    }

    private void remember(double move) {
        moves[moveNext] = move;
        moveNext = (moveNext + 1) % UNREST_WINDOW;
        if (moveCount < UNREST_WINDOW) moveCount++;
    }

    /** The mean move of the last prices in steps: a quarter step per price is quiet, most of a step restless. */
    private double unrest() {
        if (moveCount == 0 || pointsPerStep <= 0) return 0;
        double sum = 0;
        for (int i = 0; i < moveCount; i++) sum += moves[i];
        double steps = sum / moveCount / pointsPerStep;
        return Math.max(0, Math.min(1, (steps - 0.24) / 0.6));
    }
}
