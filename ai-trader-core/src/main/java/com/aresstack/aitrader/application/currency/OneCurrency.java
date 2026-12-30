package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Amounts of several currencies brought into one, so that they can be added up or compared, e.g. what the members of
 * an index are worth. The common currency is the one most of the amounts are in: as few as possible depend on a rate.
 *
 * @param currency the common currency; empty without amounts
 * @param amounts  every amount in that currency, unrounded and in the order given; empty when one cannot be converted
 * @param missing  the sentence why they cannot be brought together; empty when they could
 */
public record OneCurrency<K>(String currency, Map<K, BigDecimal> amounts, String missing) {
    public OneCurrency {
        amounts = Collections.unmodifiableMap(new LinkedHashMap<>(amounts));
    }

    public static <K> OneCurrency<K> of(Map<K, Money> amounts, CurrencyRates rates) {
        Map<String, Integer> named = new LinkedHashMap<>();
        for (Money amount : amounts.values()) named.merge(amount.currency(), 1, Integer::sum);
        if (named.size() > 1 && named.keySet().stream().anyMatch(currency -> CurrencyUnit.of(currency).isEmpty())) {
            return new OneCurrency<>("", Map.of(), "Bei einem Teil der Beträge ist die Währung nicht bekannt.");
        }
        // Of equally frequent ones the first named: the answer does not depend on chance.
        String common = named.entrySet().stream().reduce((first, second) -> second.getValue() > first.getValue() ? second : first)
                .map(Map.Entry::getKey).orElse("");
        Map<String, ExchangeRate> known = new LinkedHashMap<>();
        for (String currency : named.keySet()) {
            if (currency.equals(common)) continue;
            Optional<ExchangeRate> rate = rates.rate(currency, common);
            // A part of the amounts would look like the whole.
            if (rate.isEmpty()) {
                String why = rates.missing(currency, common);
                return new OneCurrency<>(common, Map.of(), why.isBlank() ? "Der Wechselkurs ist gerade erst eingetroffen." : why);
            }
            known.put(currency, rate.get());
        }
        Map<K, BigDecimal> converted = new LinkedHashMap<>();
        amounts.forEach((key, amount) -> converted.put(key, amount.currency().equals(common) ? amount.amount()
                : known.get(amount.currency()).convert(amount.amount())));
        return new OneCurrency<>(common, converted, "");
    }

    public boolean complete() {
        return missing.isEmpty();
    }
}
