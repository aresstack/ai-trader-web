package com.aresstack.aitrader.domain.replay;

import java.util.Objects;

/**
 * How a case ended. Results are in percent of the amount after fees, prices are converted like
 * those of {@link SeenBar}, days count from the day asked about.
 *
 * @param percent     what the user made; 0 when nothing was bought
 * @param risk        the same as a multiple of what was risked at the purchase; NaN when nothing was bought
 * @param entry       purchase price, NaN without a purchase; {@code entryDay} belongs to it
 * @param exit        selling price, NaN without a purchase; {@code exitDay} is the day the case ended for the user
 * @param held        what buying at once and holding to the last day would have made
 * @param chance      what somebody makes on average who decides by chance
 * @param right       whether the decision was right, see {@link ReplaySession}
 * @param chanceRight how often a decision by chance is right, 0 to 1
 * @param best        the most the position was ahead, in percent before fees; 0 without a purchase
 * @param afterwards  what the price did from the user's last day to the end of the case, in percent
 * @param stopRange   distance of the stop from the purchase price in usual daily ranges; NaN without a purchase
 */
public record ReplayResult(Ending ending, double percent, double risk, int entryDay, double entry, int exitDay, double exit,
                           double held, double chance, boolean right, double chanceRight, double best, double afterwards,
                           double stopRange, boolean stopLowered) {
    public enum Ending {
        /** The user sold. */
        SOLD,
        /** The stop was reached. */
        STOPPED,
        /** The target was reached. */
        TARGET,
        /** Still held on the last day. */
        LAST_DAY,
        /** Nothing was bought. */
        LEFT,
        /** One of the offered answers was given. */
        ANSWERED
    }

    public ReplayResult {
        Objects.requireNonNull(ending, "ending");
    }

    public boolean bought() {
        return !Double.isNaN(entry);
    }

    /** Trading days between purchase and sale. */
    public int holdingDays() {
        return bought() ? exitDay - entryDay : 0;
    }
}
