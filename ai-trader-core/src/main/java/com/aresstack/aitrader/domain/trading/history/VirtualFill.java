package com.aresstack.aitrader.domain.trading.history;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A simulated execution. A buy fills at a tradable ask after the signal was confirmed, a sale at
 * the bid; a drawn high alone fills nothing. Where the data cannot decide, the fill is
 * indeterminate instead of assumed.
 *
 * @param certainty whether the data proves the fill
 * @param price     fill price; {@code null} unless filled
 * @param time      fill time; {@code null} unless filled
 */
public record VirtualFill(String id, OrderDraft.Side side, OrderIntent intent, Certainty certainty, BigDecimal quantity,
                          BigDecimal price, Instant time, FeeQuote fee, List<Finding> findings) {
    public enum Certainty {
        FILLED,
        NOT_FILLED,
        /** Interrupted data or no proven executable volume: neither assumed filled nor missed. */
        INDETERMINATE
    }

    public VirtualFill {
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(certainty, "certainty");
        findings = findings == null ? List.of() : List.copyOf(findings);
        if (certainty == Certainty.FILLED && (price == null || time == null)) {
            throw new IllegalArgumentException("A filled order needs price and time.");
        }
    }
}
