package com.aresstack.aitrader.domain.trading.history;

import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * One position of the virtual parallel portfolio: what a plan's signals would hold, next to and
 * never mixed with the real depot. Capital bound here cannot be used twice.
 */
public record ShadowPosition(PlanId planId, InstrumentRef product, BigDecimal quantity, Money cost,
                             Optional<Money> valueAtBid, Optional<Money> realised, List<VirtualFill> fills) {
    public ShadowPosition {
        valueAtBid = valueAtBid == null ? Optional.empty() : valueAtBid;
        realised = realised == null ? Optional.empty() : realised;
        fills = fills == null ? List.of() : List.copyOf(fills);
    }
}
