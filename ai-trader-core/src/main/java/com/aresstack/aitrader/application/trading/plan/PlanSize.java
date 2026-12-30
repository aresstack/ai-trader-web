package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;

/**
 * How many pieces a plan means and what they are in money. Without a number of the user's own the sale at the stop costs
 * no more than the user is ready to lose, fees included, and the purchase ties up no more than one trade may. Pieces of
 * the share itself, or of the product chosen for the plan.
 *
 * @param quantity    whole pieces; zero when not even one fits
 * @param price       what one piece costs when the share stands at the entry
 * @param atStop      what one piece brings at the stop
 * @param atTarget    what one piece brings at the target
 * @param currency    currency of these three
 * @param stake       price of all pieces in euro, without fees
 * @param loss        what the sale at the stop loses in euro, fees included
 * @param gain        what the sale at the target gains in euro, fees taken off; negative when it loses even there
 * @param feesAssumed whether the tariff does not name the fees, see {@link com.aresstack.aitrader.application.trading.desk.TypicalCosts}
 * @param limit       what kept the number from being larger; null when the user named it
 */
public record PlanSize(BigDecimal quantity, BigDecimal price, BigDecimal atStop, BigDecimal atTarget, String currency,
                       Money stake, Money loss, Money gain, boolean feesAssumed, PositionSize.Limit limit) {
    /** Not even one piece fits. */
    public boolean none() {
        return quantity.signum() == 0;
    }
}
