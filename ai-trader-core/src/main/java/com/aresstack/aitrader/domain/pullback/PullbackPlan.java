package com.aresstack.aitrader.domain.pullback;

/**
 * Where an entry would make sense, worked out from the prices only.
 *
 * @param entryLow  lower end of the zone
 * @param entryHigh upper end of the zone
 * @param stop      below this price the idea has failed
 * @param trigger   the close to wait for; it says that buyers are back
 * @param waitFor   the same as a sentence
 */
public record PullbackPlan(double entryLow, double entryHigh, double stop, double trigger, String waitFor) {
    public PullbackPlan {
        waitFor = waitFor == null ? "" : waitFor;
    }

    /** What would be lost between the upper end of the zone and the stop, in percent of the price. */
    public double risk() {
        return entryHigh <= 0 ? 0 : (entryHigh - stop) / entryHigh * 100;
    }
}
