package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.Money;

import java.time.LocalDate;
import java.util.Optional;

/**
 * The one place for exchange rates: the running price of the connection when it quotes the pair, else the
 * daily reference rate of the European Central Bank, also for days in the past. Every window, evaluation and
 * advisor converts through this service, so the same amount is the same everywhere.
 *
 * <p>No call waits for anybody: what is not at hand is fetched in the background, and {@link #onChange} says
 * when it has arrived. A rate is never guessed; an empty answer comes with a reason ({@link #missing}).
 *
 * <p>Currencies are three-letter codes; price units such as pence ("GBX") are understood.
 */
public interface CurrencyRates {
    /** What one unit of {@code from} costs in {@code to} now. */
    Optional<ExchangeRate> rate(String from, String to);

    /** The rate that applied on a day; for today the same as {@link #rate}, for a day to come empty. */
    Optional<ExchangeRate> rateOn(String from, String to, LocalDate day);

    /** Why there is no rate, as a sentence for the user. */
    String missing(String from, String to);

    /** Told when a rate that was missing or old may be there now; on a background thread. */
    Subscription onChange(Runnable listener);

    /** An amount in another currency at the present rate, unrounded. */
    default Optional<Money> convert(Money amount, String to) {
        return amount == null ? Optional.empty() : rate(amount.currency(), to).map(rate -> rate.convert(amount));
    }

    /** An amount in another currency at the rate of a day, unrounded. */
    default Optional<Money> convertOn(Money amount, String to, LocalDate day) {
        return amount == null ? Optional.empty() : rateOn(amount.currency(), to, day).map(rate -> rate.convert(amount));
    }

    /** Knows no rate but the one between equal currencies; for parts that run without the service. */
    static CurrencyRates none() {
        return NoRates.INSTANCE;
    }
}
