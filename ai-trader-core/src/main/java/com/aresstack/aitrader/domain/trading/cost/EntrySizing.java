package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * How many pieces a budget buys at the ask after purchase costs, and whether the planned exits
 * work with that size. A budget that is too small is explained; the decision stays with the user.
 *
 * @param maxQuantity     largest quantity the budget finances, respecting minimum size and lot size
 * @param purchaseVolume  that quantity times the ask
 * @param purchaseFee     fee of the purchase
 * @param exitPreview     the planned exits priced for that quantity; empty when none were asked for
 */
public record EntrySizing(BigDecimal maxQuantity, Money purchaseVolume, FeeQuote purchaseFee,
                          Optional<SalePlan> exitPreview, List<Finding> findings) {
    public EntrySizing {
        exitPreview = exitPreview == null ? Optional.empty() : exitPreview;
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
