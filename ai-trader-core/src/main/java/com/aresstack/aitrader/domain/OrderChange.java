package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Requested change of an open order; {@code null} keeps the current value.
 *
 * <p>The quantity is the new total order size including what has already been executed, as in
 * the legacy change parameters. At least one value has to change.
 */
public record OrderChange(BigDecimal quantity, BigDecimal limit, BigDecimal stop, LocalDate validUntil) {
    public OrderChange {
        if (quantity == null && limit == null && stop == null && validUntil == null) {
            throw new IllegalArgumentException("An order change needs at least one new value.");
        }
        if (quantity != null && quantity.signum() <= 0) throw new IllegalArgumentException("quantity must be positive.");
        if (limit != null && limit.signum() <= 0) throw new IllegalArgumentException("limit must be positive.");
        if (stop != null && stop.signum() <= 0) throw new IllegalArgumentException("stop must be positive.");
    }
}
