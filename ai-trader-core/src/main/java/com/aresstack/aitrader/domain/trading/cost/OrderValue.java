package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.Money;

import java.util.Objects;
import java.util.Optional;

/**
 * What one order comes to, in the currency the account is kept in: its value at one price, the fee and both together.
 * What is not known stays empty, and an unknown fee is never shown as free.
 *
 * @param volume quantity times price, in the currency of the price
 * @param rate   what one unit of that currency costs in the account's; empty when no rate is known
 * @param value  the volume in the account's currency; empty without a rate
 * @param fee    the fee of this order
 * @param total  a purchase's value plus the fee, a sale's value minus it; empty while value or fee is unknown
 */
public record OrderValue(Money volume, Optional<ExchangeRate> rate, Optional<Money> value, FeeQuote fee, Optional<Money> total) {
    public OrderValue {
        Objects.requireNonNull(volume, "volume");
        Objects.requireNonNull(fee, "fee");
        rate = rate == null ? Optional.empty() : rate;
        value = value == null ? Optional.empty() : value;
        total = total == null ? Optional.empty() : total;
        if (total.isPresent() && (value.isEmpty() || fee.total().isEmpty())) {
            throw new IllegalArgumentException("A total needs a value and a known fee.");
        }
    }

    /** Whether an exchange rate was needed to say what the order is worth. */
    public boolean converted() {
        return rate.isPresent() && !rate.get().same();
    }

    /** The best that can be said about the amount: with the fee where it is known, else without. */
    public Optional<Money> amount() {
        return total.isPresent() ? total : value;
    }
}
