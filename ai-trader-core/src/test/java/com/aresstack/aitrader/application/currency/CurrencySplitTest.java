package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.domain.currency.CurrencyEffect;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One dollar costs 0.80 euros in May, 1.00 in June and 0.625 now. */
class CurrencySplitTest {
    static final LocalDate MAY = LocalDate.of(2026, 5, 11), JUNE = LocalDate.of(2026, 6, 8), NOW = LocalDate.of(2026, 7, 6);
    static final CurrencyRates RATES = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB",
            List.of(MAY, JUNE, NOW), Map.of("USD", new double[] {1.25, 1.00, 1.60}))),
            Clock.fixed(Instant.parse("2026-07-06T16:00:00Z"), ZoneOffset.UTC), Runnable::run);

    private final CurrencySplit split = new CurrencySplit(RATES, "EUR");

    /** 1,000 dollars each for 800 and for 1,000 euros; the 2,000 dollars have grown to 2,400. */
    @Test void moneyChangedOnTwoDaysCountsWithTheRateOnAverage() {
        CurrencyEffect effect = split.held("USD", List.of(bought(MAY, "4", "800"), bought(JUNE, "4", "1000")), Money.eur("1800"), Money.eur("1500")).orElseThrow();

        assertEquals("250.00", cents(effect.price().amount()), "400 dollars at 0.625");
        assertEquals("-550.00", cents(effect.exchange().amount()), "2,000 dollars cost 1,800 euros and are 1,250 now");
        assertEquals("-300.00", cents(effect.total().amount()));
        assertEquals("0.9000", effect.then().setScale(4, RoundingMode.HALF_UP).toPlainString());
        assertEquals("-30.56", cents(effect.changePercent()));
    }

    /** The bank changed the money itself, at 0.78 euros for a dollar and not at the 0.80 of that day. */
    @Test void aRateThePurchaseStatesIsBetterThanTheOneOfTheDay() {
        ExchangeRate stated = new ExchangeRate("USD", "EUR", new BigDecimal("0.78"), ExchangeRate.Kind.QUOTED, MAY, null, "", DataQuality.LIVE);
        CurrencySplit.Purchase purchase = new CurrencySplit.Purchase(MAY, new BigDecimal("4"), new BigDecimal("780"), stated);

        CurrencyEffect effect = split.held("USD", List.of(purchase), Money.eur("780"), Money.eur("625")).orElseThrow();
        assertEquals("0.00", cents(effect.price().amount()), "it is worth the same 1,000 dollars");
        assertEquals("-155.00", cents(effect.exchange().amount()));

        // Paid in dollars for a security that depends on something else: the rate of the day counts.
        assertTrue(split.held("GBP", List.of(purchase), Money.eur("780"), Money.eur("625")).isEmpty());
    }

    @Test void theOldestPiecesAreSoldFirst() {
        List<CurrencySplit.Purchase> purchases = List.of(bought(MAY, "4", "800"), bought(JUNE, "4", "1000"));

        // Four from May: 1,000 dollars from 0.80 to 1.00. Two from June: 500 dollars from 1.00 to 0.625.
        BigDecimal exchange = split.sold("USD", purchases, List.of(new CurrencySplit.Sale(JUNE, new BigDecimal("4")), new CurrencySplit.Sale(NOW, new BigDecimal("2")))).orElseThrow();
        assertEquals("12.50", cents(exchange), "200.00 won and 187.50 lost");
        assertTrue(split.sold("USD", purchases, List.of(new CurrencySplit.Sale(NOW, new BigDecimal("9")))).isEmpty(), "more than was bought");
    }

    @Test void withoutARateNothingIsGuessed() {
        assertTrue(split.held("CHF", List.of(bought(MAY, "1", "100")), Money.eur("100"), Money.eur("110")).isEmpty());
        assertTrue(split.held("USD", List.of(bought(LocalDate.of(1998, 1, 5), "1", "100")), Money.eur("100"), Money.eur("110")).isEmpty(), "older than the euro");
        assertTrue(split.held("USD", List.of(), Money.eur("100"), Money.eur("110")).isEmpty());
        assertTrue(split.sold("CHF", List.of(bought(MAY, "1", "100")), List.of(new CurrencySplit.Sale(NOW, BigDecimal.ONE))).isEmpty());
    }

    static CurrencySplit.Purchase bought(LocalDate day, String quantity, String cost) {
        return new CurrencySplit.Purchase(day, new BigDecimal(quantity), new BigDecimal(cost));
    }

    static String cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
