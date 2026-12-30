package com.aresstack.aitrader.application.practice;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * What can be said about an order for a practice account before it is sent. Amounts in euros.
 *
 * @param available money a new purchase can use
 * @param held      pieces of the instrument in the account
 * @param free      pieces no open sale has claimed
 * @param costs     value and fee; empty while a price or an exchange rate is missing
 * @param missing   why there are no costs, in German; empty when there are
 */
public record PracticeCheck(BigDecimal available, BigDecimal held, BigDecimal free, Optional<Costs> costs, String missing) {
    /**
     * @param value    order value in euros
     * @param fee      fee in euros
     * @param assumed  whether the fee is the account's assumption instead of a tariff's figure
     * @param price    price it was worked out with, in {@code currency}
     * @param basis    what that price is, in German
     */
    public record Costs(BigDecimal value, BigDecimal fee, boolean assumed, BigDecimal price, String currency, String basis) {
        /** What a purchase takes from the account. */
        public BigDecimal total() {
            return value.add(fee);
        }
    }
}
