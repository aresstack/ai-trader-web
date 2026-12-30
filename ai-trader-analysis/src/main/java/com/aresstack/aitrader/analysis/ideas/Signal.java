package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.domain.ideas.Horizon;

/**
 * A rule's verdict at the close of one day: this could be bought, with this stop and this target. It rests on
 * nothing that became known later.
 *
 * @param index  the day whose close completed it
 * @param stop   below the close
 * @param target above the close
 * @param from   the day the observed shape begins, for the explanation
 * @param detail what the rule noticed on the way, for its own explanation; may be {@code null}
 */
record Signal(int index, double stop, double target, Horizon horizon, int from, Object detail) {
    /** The chance as a multiple of the risk when bought at a price; negative when the price is beyond stop or target. */
    double ratio(double price) {
        return price <= stop || price >= target ? -1 : (target - price) / (price - stop);
    }
}
