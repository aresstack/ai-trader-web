package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.DataQuality;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/** The service without any source: equal currencies need no rate, everything else has none. */
enum NoRates implements CurrencyRates {
    INSTANCE;

    @Override public Optional<ExchangeRate> rate(String from, String to) {
        return same(from, to, DataQuality.LIVE);
    }

    @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
        return rate(from, to);
    }

    @Override public String missing(String from, String to) {
        return rate(from, to).isPresent() ? "" : "Keine Quelle für Wechselkurse.";
    }

    @Override public Subscription onChange(Runnable listener) {
        return () -> { };
    }

    /** The rate between two units of one currency: 1, or a hundredth from pence to pounds. */
    static Optional<ExchangeRate> same(String from, String to, DataQuality quality) {
        Optional<CurrencyUnit> source = CurrencyUnit.of(from);
        Optional<CurrencyUnit> target = CurrencyUnit.of(to);
        if (source.isEmpty() || target.isEmpty() || !source.get().currency().equals(target.get().currency())) return Optional.empty();
        return Optional.of(new ExchangeRate(source.get().code(), target.get().code(), units(source.get(), target.get()),
                ExchangeRate.Kind.SAME, null, null, "identische Währung", quality));
    }

    /** How many target units make one source unit when both currencies had the same value. */
    static BigDecimal units(CurrencyUnit source, CurrencyUnit target) {
        return source.perUnit() == target.perUnit() ? BigDecimal.ONE
                : BigDecimal.valueOf(target.perUnit()).divide(BigDecimal.valueOf(source.perUnit()), ExchangeRate.PRECISION);
    }
}
