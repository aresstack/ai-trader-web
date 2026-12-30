package com.aresstack.aitrader.domain.currency;

import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExchangeRateTest {
    @Test void convertsAndTurnsRound() {
        ExchangeRate dollarsPerEuro = rate("EUR", "USD", "1.25");

        assertEquals("125.00", dollarsPerEuro.convert(Money.eur("100")).toCents().amount().toPlainString());
        assertEquals("USD", dollarsPerEuro.convert(Money.eur("100")).currency());
        assertEquals("80.00", dollarsPerEuro.inverse().convert(Money.of("100", "USD")).toCents().amount().toPlainString());
        assertThrows(IllegalArgumentException.class, () -> dollarsPerEuro.convert(Money.of("1", "CHF")));
        assertThrows(IllegalArgumentException.class, () -> rate("EUR", "USD", "0"));
    }

    @Test void readsLikeAPriceWithTheEuroInFront() {
        assertEquals("1 EUR = 1,0662 USD", rate("EUR", "USD", "1.0662").text());
        assertEquals("1 EUR = 1,2500 USD", rate("USD", "EUR", "0.8").text());
        assertEquals("1 EUR = 173,57 JPY", rate("EUR", "JPY", "173.57").text());
        assertEquals("1 EUR = 19.694,42 IDR", rate("EUR", "IDR", "19694.42").text());
        assertEquals("1 EUR = 0,83415 GBP", rate("EUR", "GBP", "0.83415").text());
        assertEquals("1 EUR = 1,0662 USD, Referenzkurs vom 29.12.2026", rate("EUR", "USD", "1.0662").describe());
    }

    @Test void knowsPenceFromPounds() {
        assertEquals(Optional.of(new CurrencyUnit("GBP", 100)), CurrencyUnit.of("GBp"));
        assertEquals(Optional.of(new CurrencyUnit("GBP", 1)), CurrencyUnit.of("GBP"));
        assertEquals(Optional.of(new CurrencyUnit("GBP", 100)), CurrencyUnit.of("GBX"));
        assertEquals(Optional.of(new CurrencyUnit("USD", 1)), CurrencyUnit.of(" usd "));
        assertEquals(Optional.empty(), CurrencyUnit.of("Punkte"));
        assertEquals(Optional.empty(), CurrencyUnit.of(""));
        assertEquals(Optional.empty(), CurrencyUnit.of(null));
        assertTrue(CurrencyUnit.same("€", "eur"));
        assertFalse(CurrencyUnit.same("GBp", "GBP"));
    }

    @Test void findsTheCurrencyInALongerText() {
        assertEquals("USD", within("Mio. USD"));
        assertEquals("EUR", within("5,05 Mrd. EUR"));
        assertEquals("EUR", within("1,20€"));
        assertEquals("USD", within("US$ je Aktie"));
        assertEquals("GBX", within("Pence"));
        assertEquals("GBX", within("GBp"));
        assertEquals("GBP", within("Mio. GBP"));
        assertEquals("", within("KGV"), "three capital letters are not always a currency");
        assertEquals("", within("Mio. Stück"));
        assertEquals("", within("%"));
        assertEquals("", within(null));
    }

    private static String within(String text) {
        return CurrencyUnit.within(text).map(CurrencyUnit::code).orElse("");
    }

    /** A share in dollars rises by 10 %, the dollar falls from 0.90 to 0.81 euros: less than before in euros. */
    @Test void splitsAGainIntoPriceAndCurrency() {
        CurrencyEffect effect = CurrencyEffect.of(Money.eur("900"), Money.eur("891"), rate("USD", "EUR", "0.90"), rate("USD", "EUR", "0.81")).orElseThrow();

        // 1,000 dollars grew to 1,100: 100 dollars at 0.81; the 1,000 dollars lost 9 cents each.
        assertEquals("81.00", cents(effect.price()));
        assertEquals("-90.00", cents(effect.exchange()));
        assertEquals("-9.00", cents(effect.total()));
        assertEquals("USD", effect.foreign());
        assertEquals("-10.00", effect.changePercent().setScale(2, RoundingMode.HALF_UP).toPlainString());
    }

    @Test void withoutAChangeOfTheRateThePriceMadeEverything() {
        CurrencyEffect effect = CurrencyEffect.of(Money.eur("900"), Money.eur("1000"), rate("USD", "EUR", "0.9"), rate("USD", "EUR", "0.9")).orElseThrow();

        assertEquals("100.00", cents(effect.price()));
        assertEquals("0.00", cents(effect.exchange()));
    }

    @Test void ratesOfOtherCurrenciesSplitNothing() {
        assertTrue(CurrencyEffect.of(Money.eur("900"), Money.eur("891"), rate("USD", "EUR", "0.9"), rate("GBP", "EUR", "1.1")).isEmpty());
        assertTrue(CurrencyEffect.of(Money.of("900", "CHF"), Money.eur("891"), rate("USD", "EUR", "0.9"), rate("USD", "EUR", "0.8")).isEmpty());
        assertTrue(CurrencyEffect.of(Money.eur("900"), Money.eur("891"), null, rate("USD", "EUR", "0.8")).isEmpty());
    }

    private static String cents(Money money) {
        return money.toCents().amount().toPlainString();
    }

    private static ExchangeRate rate(String from, String to, String value) {
        return new ExchangeRate(from, to, new BigDecimal(value), ExchangeRate.Kind.REFERENCE, LocalDate.of(2026, 12, 29), null, "Referenzkurs",
                DataQuality.DELAYED);
    }
}
