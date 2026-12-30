package com.aresstack.aitrader.domain.currency;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * The gain of an investment in another currency split in two: what the price of the security did and
 * what the exchange rate did to the money invested.
 *
 * <p>The currency part is the invested amount times the change of the rate since the purchase: what the
 * position would have gained or lost had the price of the security stood still. The rest is the price
 * part. Both add up to the whole result exactly, also for a security that is traded in euros at home
 * and priced in dollars abroad, because its euro price carries the dollar with it.
 *
 * @param price    part of the result that the price of the security made
 * @param exchange part of the result that the exchange rate made
 * @param foreign  currency the security really depends on, e.g. "USD"
 * @param then     value of one unit of {@code foreign} on the day of the purchase
 * @param now      value of one unit of {@code foreign} at the end
 */
public record CurrencyEffect(Money price, Money exchange, String foreign, BigDecimal then, BigDecimal now) {

    /**
     * @param cost  what was paid, in the investor's currency
     * @param value what it is worth or was sold for, in the investor's currency
     * @param then  rate of the purchase day from the foreign currency into the investor's
     * @param now   rate at the end, the same direction
     * @return empty when there is no other currency or the rates do not fit the amounts
     */
    public static Optional<CurrencyEffect> of(Money cost, Money value, ExchangeRate then, ExchangeRate now) {
        if (cost == null || value == null || then == null || now == null || now.same()) return Optional.empty();
        if (!then.from().equals(now.from()) || !then.to().equals(now.to())) return Optional.empty();
        if (!cost.currency().equals(now.to()) || !value.currency().equals(now.to())) return Optional.empty();
        BigDecimal change = now.value().divide(then.value(), ExchangeRate.PRECISION).subtract(BigDecimal.ONE);
        Money exchange = cost.times(change);
        return Optional.of(new CurrencyEffect(value.minus(cost).minus(exchange), exchange, now.from(), then.value(), now.value()));
    }

    /** The whole result: price part and exchange part together. */
    public Money total() {
        return price.plus(exchange);
    }

    /** Change of the foreign currency since the purchase in percent; positive when it became more expensive. */
    public BigDecimal changePercent() {
        return now.divide(then, ExchangeRate.PRECISION).subtract(BigDecimal.ONE).multiply(BigDecimal.valueOf(100));
    }
}
