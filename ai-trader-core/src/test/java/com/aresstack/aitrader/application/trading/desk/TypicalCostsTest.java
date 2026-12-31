package com.aresstack.aitrader.application.trading.desk;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.strategy.ReviewCosts;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TypicalCostsTest {
    private static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");

    @Test void theTariffAnswersForTheUsualStake() {
        List<FeeRequest> asked = new ArrayList<>();
        CostPlanning costs = (CostPlanning) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {CostPlanning.class}, (proxy, method, arguments) -> {
            asked.add((FeeRequest) arguments[0]);
            return FeeQuote.estimated(Money.eur("12.40"), "1", "rule");
        });
        ReviewCosts review = TypicalCosts.review(costs, "XETRA", new BigDecimal("300"), Money.eur("2000"), NOW);
        assertFalse(review.assumed());
        // 12.40 of 2000 euro are 0.62 percent, plus half the gap between the two prices.
        assertEquals(0.62 + TypicalCosts.HALF_SPREAD, review.buyPercent(), 1e-9);
        assertEquals(0.62 + TypicalCosts.HALF_SPREAD, review.sellPercent(), 1e-9);
        assertEquals(new BigDecimal("6"), asked.get(0).quantity(), "whole pieces for the stake");
        assertTrue(review.basis().startsWith("Bei 2.000 € Einsatz 12,40 € für den Kauf"), review.basis());
        assertFalse(review.basis().contains("angenommen"));
    }

    @Test void aWarrantCostsTheFeeOfAnyIssuerAndItsGapIsNotCountedTwice() {
        List<FeeRequest> asked = new ArrayList<>();
        CostPlanning costs = (CostPlanning) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {CostPlanning.class}, (proxy, method, arguments) -> {
            asked.add((FeeRequest) arguments[0]);
            return FeeQuote.estimated(Money.eur("10"), "1", "rule");
        });
        ReviewCosts warrant = TypicalCosts.warrant(costs, Money.eur("2000"), NOW);
        assertEquals(0.5, warrant.buyPercent(), 1e-9);
        assertEquals(0.5, warrant.sellPercent(), 1e-9);
        assertEquals("WARRANT", asked.get(0).productGroup());
        assertEquals("", asked.get(0).issuer(), "no issuer the bank has an agreement with");
        assertTrue(warrant.basis().startsWith("Bei 2.000 € Einsatz 10 € für den Kauf und 10 € für den Verkauf"), warrant.basis());
    }

    @Test void withoutATariffAnAssumptionIsCalledOne() {
        ReviewCosts review = TypicalCosts.review(CostPlanning.unavailable("kein Tarif"), "XETRA", new BigDecimal("50"), Money.eur("2500"), NOW);
        assertTrue(review.assumed());
        assertEquals(0.4 + TypicalCosts.HALF_SPREAD, review.buyPercent(), 1e-9);
        assertTrue(review.basis().contains("angenommen"), review.basis());
    }
}
