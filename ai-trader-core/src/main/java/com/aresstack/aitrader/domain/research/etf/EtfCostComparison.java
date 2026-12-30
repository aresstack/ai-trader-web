package com.aresstack.aitrader.domain.research.etf;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * What a purchase of one tradable variant costs up to the exit, before taxes: the pieces a budget
 * buys at the ask, the result of selling at once at the bid and the bid needed to cover the costs
 * or to keep a chosen profit. Result = q × (bid − ask) − purchase costs − sale costs; the spread
 * is in the two prices and is not deducted again. An unknown fee leaves every figure built on it empty.
 * Prices are in the listing's currency, every amount is in the currency of the budget.
 *
 * @param quantity        largest whole number of pieces the budget pays for including purchase costs; zero when none
 * @param purchaseVolume  quantity times ask
 * @param outlay          purchase volume plus purchase costs; empty when the fee is unknown
 * @param remainingBudget budget minus outlay; empty when the fee is unknown
 * @param saleFeeNow      fee of selling the quantity at the current bid
 * @param immediateExit   result of selling at once at the bid; empty when a fee or the bid is unknown
 * @param breakEven       smallest valid bid that covers all trading costs
 * @param targets         smallest valid bid per chosen profit after trading costs
 * @param gridVerified    whether the needed bids were searched on the venue's known price grid
 */
public record EtfCostComparison(Listing listing, BigDecimal ask, Optional<BigDecimal> bid, Money budget,
                                BigDecimal quantity, Money purchaseVolume, FeeQuote purchaseFee, PromotionCheck purchasePromotion,
                                Optional<Money> outlay, Optional<Money> remainingBudget, FeeQuote saleFeeNow,
                                PromotionCheck salePromotion, Optional<Money> immediateExit, PriceTarget breakEven,
                                List<PriceTarget> targets, boolean gridVerified, List<Finding> findings) {
    /**
     * @param profit    wanted result after trading costs, zero for the break-even
     * @param bid       smallest valid bid that reaches it; empty when a fee is unknown or none was found
     * @param fee       sale fee at that bid, determined anew at the target price
     * @param result    result at that bid
     * @param moveFromBid needed rise from the current bid in percent; empty without a current bid
     */
    public record PriceTarget(Money profit, Optional<BigDecimal> bid, FeeQuote fee, Optional<Money> result,
                              Optional<BigDecimal> moveFromBid) {
        public PriceTarget {
            bid = bid == null ? Optional.empty() : bid;
            result = result == null ? Optional.empty() : result;
            moveFromBid = moveFromBid == null ? Optional.empty() : moveFromBid;
        }
    }

    public EtfCostComparison {
        bid = bid == null ? Optional.empty() : bid;
        outlay = outlay == null ? Optional.empty() : outlay;
        remainingBudget = remainingBudget == null ? Optional.empty() : remainingBudget;
        immediateExit = immediateExit == null ? Optional.empty() : immediateExit;
        targets = targets == null ? List.of() : List.copyOf(targets);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    /** Ask minus bid; empty without a bid. */
    public Optional<BigDecimal> spread() {
        return bid.map(ask::subtract);
    }

    public Optional<PriceTarget> target(String profit) {
        BigDecimal wanted = new BigDecimal(profit);
        return targets.stream().filter(target -> target.profit().amount().compareTo(wanted) == 0).findFirst();
    }
}
