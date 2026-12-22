package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One real product offered for comparison, frozen as it was known at that moment: terms, quote
 * and order constraints. Only products a finder or the broker actually returned become
 * candidates; nothing is invented.
 */
public record ProductCandidate(DerivativeTerms terms, QuoteSnapshot quote, BigDecimal minimumQuantity,
                               BigDecimal quantityStep, PriceGrid grid) {
    public ProductCandidate {
        Objects.requireNonNull(terms, "terms");
        Objects.requireNonNull(quote, "quote");
        grid = grid == null ? PriceGrid.unknown() : grid;
    }
}
