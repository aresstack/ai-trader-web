package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Outcome;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Answers with chosen figures, for tests that do not calculate any. */
public final class AnswerFixtures {
    public static final LocalDate TODAY = LocalDate.parse("2026-03-02");

    private AnswerFixtures() {
    }

    public static ProductAnswer answer(ProductType type, String wkn, LocalDate end, String bid, String ask, Double delta, Double volatility, Double distance, Fit fit, double score) {
        DerivativeTerms terms = new DerivativeTerms(InstrumentRef.ofWkn(wkn, ""), type, Optional.empty(), "EUR", "EUR", new BigDecimal("100"), null,
                distance == null ? null : new BigDecimal("80"), new BigDecimal("0.1"), end, end, null, false, false, "Demo Emittent", Set.of(), "Test",
                Instant.parse("2026-03-02T09:30:00Z"));
        Outcome outcome = new Outcome(new BigDecimal("100"), new BigDecimal(bid), Money.eur("0"), BigDecimal.ZERO, false);
        return new ProductAnswer(terms, new BigDecimal(bid), new BigDecimal(ask), BigDecimal.TEN, Money.eur("10"), outcome, outcome, outcome, outcome, Optional.empty(),
                Optional.empty(), Money.eur("0"), Optional.ofNullable(distance).map(BigDecimal::valueOf), Money.eur("0"), Optional.empty(), Money.eur("10"),
                BigDecimal.ONE, Optional.ofNullable(delta).map(BigDecimal::valueOf), Optional.ofNullable(volatility).map(BigDecimal::valueOf), false,
                Optional.empty(), fit, score, List.of());
    }

    /** A purchase of 1,000 EUR with these results: the target reached, nothing happened, the bad case. */
    public static ProductAnswer results(String target, String quiet, String bad, Fit fit) {
        ProductAnswer plain = answer(ProductType.CLASSIC_CALL, "DEMO01", TODAY.plusDays(200), "0.99", "1.00", 0.6, 0.3, null, fit, 1);
        return new ProductAnswer(plain.terms(), plain.bid(), plain.ask(), plain.quantity(), Money.eur("1000"), outcome(target), outcome(quiet), outcome(bad), outcome(bad), Optional.of(outcome(bad)),
                plain.breakEven(), plain.lossPerDay(), plain.barrierDistance(), plain.spreadCost(), plain.fees(), plain.largestLoss(), plain.leverage(), plain.delta(),
                plain.impliedVolatility(), false, plain.greeks(), fit, 1, List.of());
    }

    private static Outcome outcome(String result) {
        return new Outcome(new BigDecimal("100"), BigDecimal.ONE, Money.eur(result), new BigDecimal(result).movePointLeft(3), false);
    }

    public static FittingProduct product(String wkn, Fit fit, int broken, double score) {
        ProductAnswer answer = answer(ProductType.CLASSIC_CALL, wkn, TODAY.plusDays(200), "0.99", "1.00", 0.6, 0.3, null, fit, score);
        List<ProductRules.Check> checks = java.util.stream.IntStream.range(0, 3)
                .mapToObj(i -> new ProductRules.Check(ProductRules.Rule.values()[i], i >= broken, "")).toList();
        return new FittingProduct(ProductFamily.WARRANT, answer, checks, "");
    }
}
