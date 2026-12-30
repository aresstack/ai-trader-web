package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The exchange rates of one calculation: the same day has the same rate from its first to its last step, even
 * while the market moves. For one calculation on one thread.
 */
final class Exchange {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final CurrencyRates rates;
    private final Map<String, Optional<ExchangeRate>> known = new HashMap<>();

    Exchange(CurrencyRates rates) {
        this.rates = rates == null ? CurrencyRates.none() : rates;
    }

    /** The unit a venue quotes a security in, as amounts carry it ("GBX" for pence); euros when it names none. */
    static String unit(Listing listing) {
        String written = listing == null ? null : listing.currency();
        if (written == null || written.isBlank()) return "EUR";
        return CurrencyUnit.of(written).map(CurrencyUnit::code).orElse(written.strip());
    }

    /** The rate of this moment. */
    Optional<ExchangeRate> present(String from, String to) {
        return known.computeIfAbsent(from + ">" + to, key -> rates.rate(from, to));
    }

    /** The rate of a day; an order planned for a day to come is calculated with the present one. */
    Optional<ExchangeRate> rate(String from, String to, LocalDate day) {
        return known.computeIfAbsent(from + ">" + to + "@" + day, key -> {
            Optional<ExchangeRate> applied = rates.rateOn(from, to, day);
            return applied.isPresent() ? applied : rates.rate(from, to).filter(present -> present.day() == null || present.day().isBefore(day));
        });
    }

    /** Why there is no rate at this moment, as a sentence. */
    String missing(String from, String to) {
        return rates.missing(from, to);
    }

    /** Why there is no rate for the day, as a sentence. */
    String missing(String from, String to, LocalDate day) {
        String reason = rates.missing(from, to);
        return reason.isEmpty() ? "Für den " + DAY.format(day) + " gibt es keinen Wechselkurs von " + from + " nach " + to + "." : reason;
    }
}
