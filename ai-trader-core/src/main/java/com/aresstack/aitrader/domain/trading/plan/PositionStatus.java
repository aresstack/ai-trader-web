package com.aresstack.aitrader.domain.trading.plan;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * One watched position with its plan, for the depot view. A missing valuation is shown as
 * missing, never as zero; a real zero position is {@link Holdings#confirmedFlat()}.
 *
 * @param nextCheck        next review the plan schedules, e.g. a time check or the deadline
 * @param openLimits       working or planned sell limits
 * @param remainderBreakEven break-even price of the remaining pieces
 * @param realised         realised result so far, from executions only
 * @param unrealised       remaining pieces at the executable bid after costs; empty without a fresh bid or known fees
 */
public record PositionStatus(TradePlan plan, InstrumentRef product, Holdings holdings, Sourced<BigDecimal> bid,
                             Optional<Instant> nextCheck, List<PlannedOrder> openLimits,
                             Optional<BreakEven> remainderBreakEven, Optional<Money> realised,
                             Optional<Money> unrealised, List<ExitSignal> signals, List<Finding> findings) {
    public PositionStatus {
        nextCheck = nextCheck == null ? Optional.empty() : nextCheck;
        openLimits = openLimits == null ? List.of() : List.copyOf(openLimits);
        remainderBreakEven = remainderBreakEven == null ? Optional.empty() : remainderBreakEven;
        realised = realised == null ? Optional.empty() : realised;
        unrealised = unrealised == null ? Optional.empty() : unrealised;
        signals = signals == null ? List.of() : List.copyOf(signals);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    /** Realised plus unrealised; empty unless both are known. */
    public Optional<Money> total() {
        return realised.flatMap(r -> unrealised.map(r::plus));
    }
}
