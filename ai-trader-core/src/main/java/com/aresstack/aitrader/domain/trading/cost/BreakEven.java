package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * The smallest valid price at which the remaining pieces cover all costs, found by searching the
 * price grid per tariff range, because a fee may jump at a volume threshold.
 *
 * @param price    smallest covering price on the grid; empty when fees or grid are unknown or none exists
 * @param surplus  net result at that price
 * @param shortfallBelow net result one tick below, negative
 * @param fee      fee that applies at that price
 * @param gridVerified whether the price was checked against a known grid
 */
public record BreakEven(Optional<BigDecimal> price, Optional<Money> surplus, Optional<Money> shortfallBelow,
                        FeeQuote fee, boolean gridVerified, List<Finding> findings) {
    public BreakEven {
        price = price == null ? Optional.empty() : price;
        surplus = surplus == null ? Optional.empty() : surplus;
        shortfallBelow = shortfallBelow == null ? Optional.empty() : shortfallBelow;
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
