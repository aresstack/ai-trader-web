package com.aresstack.aitrader.domain.trading.history;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.PlanId;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * One simulated position from signal to last fill, or a signal that led to none: skipped signals
 * and missed moves are kept and counted.
 *
 * @param observation   signal the trade belongs to; empty for a replayed real entry
 * @param entries       entry fills
 * @param exits         exit fills
 * @param result        net result; empty while open or when a fill is indeterminate
 * @param conservative  result under the unfavourable order of events inside an ambiguous bar
 * @param favourable    result under the favourable order
 * @param maxAdversePercent worst move against the position after entry, in percent; empty without later prices
 * @param maxFavourablePercent best move in its favour after entry
 * @param missedMovePercent for a signal without entry: the move that was missed
 */
public record SimulatedTrade(String id, Optional<ObservationId> observation, Optional<PlanId> planId, Outcome outcome,
                             List<VirtualFill> entries, List<VirtualFill> exits, Optional<Money> result,
                             Optional<Money> conservative, Optional<Money> favourable,
                             Optional<BigDecimal> maxAdversePercent, Optional<BigDecimal> maxFavourablePercent,
                             Optional<BigDecimal> missedMovePercent, List<Finding> findings) {
    public enum Outcome { WIN, LOSS, NEUTRAL, OPEN, NO_ENTRY, INDETERMINATE }

    public SimulatedTrade {
        observation = or(observation);
        planId = or(planId);
        entries = entries == null ? List.of() : List.copyOf(entries);
        exits = exits == null ? List.of() : List.copyOf(exits);
        result = or(result);
        conservative = or(conservative);
        favourable = or(favourable);
        maxAdversePercent = or(maxAdversePercent);
        maxFavourablePercent = or(maxFavourablePercent);
        missedMovePercent = or(missedMovePercent);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    private static <T> Optional<T> or(Optional<T> value) {
        return value == null ? Optional.empty() : value;
    }
}
