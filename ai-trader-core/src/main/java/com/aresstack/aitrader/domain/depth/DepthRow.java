package com.aresstack.aitrader.domain.depth;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * A book entry with the values accumulated from the best price up to and including this line.
 *
 * @param entry            the provider line
 * @param cumulativeSize   unpriced plus priced quantity up to this line
 * @param cumulativePrice  size-weighted average price up to this line; empty while no priced
 *                         quantity contributes (for example on unpriced lines)
 */
public record DepthRow(BookEntry entry, BigDecimal cumulativeSize, Optional<BigDecimal> cumulativePrice) {
    public DepthRow {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(cumulativeSize, "cumulativeSize");
        cumulativePrice = cumulativePrice == null ? Optional.empty() : cumulativePrice;
    }
}
