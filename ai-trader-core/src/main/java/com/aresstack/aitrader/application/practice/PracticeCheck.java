package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.trading.cost.OrderOutlook;
import com.aresstack.aitrader.domain.practice.PracticeOrder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * What can be said about an order for a practice account before it is sent. Amounts in euros.
 *
 * @param available money a new purchase can use
 * @param held      pieces of the instrument in the account
 * @param free      pieces no open sale has claimed
 * @param costs     value and fee; empty while a price or an exchange rate is missing
 * @param missing   why there are no costs, in German; empty when there are
 * @param replaced  open sales that give up pieces for this one; empty when enough are free
 * @param refusal   why the order would be refused, e.g. for a stop above the entry, in German; empty when it would be accepted
 * @param outlook   what comes of the order in the end
 */
public record PracticeCheck(BigDecimal available, BigDecimal held, BigDecimal free, Optional<Costs> costs, String missing, List<Replaced> replaced,
                            String refusal, OrderOutlook outlook) {
    public PracticeCheck {
        replaced = List.copyOf(replaced);
    }

    /**
     * An open sale that has to give up pieces.
     *
     * @param left pieces it goes on with; zero when it is cancelled
     */
    public record Replaced(PracticeOrder order, BigDecimal left) {
    }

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
