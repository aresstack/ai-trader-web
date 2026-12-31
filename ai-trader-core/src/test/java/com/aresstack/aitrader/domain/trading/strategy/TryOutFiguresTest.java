package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.AggregationPeriod;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a strategy brought, in euro: the purchases add up to the result, whatever they were made with. */
class TryOutFiguresTest {
    private static final double STAKE = 2000;

    private static ReviewTrade trade(String bought, String sold, double result) {
        Instant from = Instant.parse(bought + "T23:00:00Z");
        return new ReviewTrade(from.minusSeconds(86_400), from, BigDecimal.TEN, sold == null ? null : Instant.parse(sold), BigDecimal.TEN, result, "", sold == null ? "" : "Ziel erreicht");
    }

    private static TryOut tryOut(List<ReviewTrade> trades, ReviewCosts costs, int term, List<LocalDate> days, List<Double> money, List<Double> held) {
        StrategyDefinition strategy = new StrategyDefinition("X", "X", StrategyDefinition.Kind.ENTRY, 1, "", "", "", List.of(), List.of(), List.of());
        StrategyTrial trial = new StrategyTrial(strategy, new StrategySpec("X", 1, Map.of(), AggregationPeriod.ONE_DAY, null), StrategyTrial.State.WAIT, null, null, "", "", "Verkauft wird nie.",
                trades, money.getLast(), 0, 0, null);
        StrategyReview review = new StrategyReview(days.getFirst(), days.getLast(), held.getLast(), 0, ReviewCosts.NONE, List.of(trial), Map.of(), List.of());
        return new TryOut(review, SellRules.OWN, costs, days, money, held, List.of(), term, trial);
    }

    private static final List<LocalDate> DAYS = List.of(LocalDate.parse("2024-06-03"), LocalDate.parse("2024-12-30"), LocalDate.parse("2025-07-01"), LocalDate.parse("2026-01-15"));

    @Test void withTheShareEverythingGoesIntoTheNextPurchase() {
        TryOutFigures figures = TryOutFigures.of(tryOut(List.of(trade("2024-06-04", "2024-06-20T23:00:00Z", 10), trade("2024-10-20", "2024-11-01T00:00:00Z", -20),
                        trade("2025-02-01", "2025-02-02T23:00:00Z", -5), trade("2026-01-10", null, 50)),
                new ReviewCosts(1, 1, false, ""), 0, DAYS, List.of(0.0, -12.0, -16.4, 25.4), List.of(0.0, 5.0, 12.0, 20.0)), STAKE);
        assertEquals(List.of(2000.0, 2200.0, 1760.0, 1672.0), figures.purchases().stream().map(purchase -> Math.round(purchase.paid() * 100) / 100.0).toList());
        assertEquals(List.of(200.0, -440.0, -88.0, 836.0), figures.purchases().stream().map(purchase -> Math.round(purchase.result() * 100) / 100.0).toList());
        assertEquals(508, figures.result(), 1e-6);
        assertEquals(figures.purchases().stream().mapToDouble(TryOutFigures.Purchase::result).sum(), figures.result(), 1e-9);
        assertEquals(25.4 * STAKE / 100, figures.result(), 1e-6, "the same as the way of the money says");
        assertEquals(400, figures.held(), 1e-9);
        assertEquals(200, figures.gain(), 1e-9, "the open purchase has not won yet");
        assertEquals(-264, figures.loss(), 1e-9);
        assertEquals(200 / 528.0, figures.perLost(), 1e-9);
        assertEquals(2, figures.losses());
        assertEquals(16.4 * STAKE / 100, figures.setback(), 1e-9);
        assertEquals(List.of(16L, 11L, 1L, 4L), figures.purchases().stream().map(TryOutFigures.Purchase::days).toList(), "the clock was put back in between");
        assertEquals(28 / 3.0, figures.duration(), 1e-9);
        // One percent of what is paid and of what comes back.
        double fees = 0;
        for (TryOutFigures.Purchase purchase : figures.purchases()) fees += purchase.paid() / 1.01 * 0.01 + (purchase.paid() + purchase.result()) / 0.99 * 0.01;
        assertEquals(fees, figures.fees(), 1e-9);
    }

    @Test void withWarrantsEveryPurchaseTakesTheSameStake() {
        TryOutFigures figures = TryOutFigures.of(tryOut(List.of(trade("2024-06-04", "2024-06-20T23:00:00Z", 40), trade("2024-10-20", "2024-11-01T00:00:00Z", -100)),
                ReviewCosts.NONE, 150, DAYS, List.of(0.0, -60.0, -60.0, -60.0), List.of(0.0, 5.0, 12.0, 20.0)), STAKE);
        assertEquals(List.of(2000.0, 2000.0), figures.purchases().stream().map(TryOutFigures.Purchase::paid).toList());
        assertEquals(-1200, figures.result(), 1e-9);
        assertEquals(0, figures.fees(), 1e-9);
    }

    @Test void theYearsAddUpAsWell() {
        TryOutFigures figures = TryOutFigures.of(tryOut(List.of(trade("2024-06-04", null, 25.4)), ReviewCosts.NONE, 0, DAYS, List.of(0.0, -12.0, -16.4, 25.4), List.of(0.0, 5.0, 12.0, 20.0)), STAKE);
        assertEquals(List.of(2024, 2025, 2026), figures.years().stream().map(TryOutFigures.Year::year).toList());
        assertEquals(-240, figures.years().get(0).result(), 1e-9);
        assertEquals(-88, figures.years().get(1).result(), 1e-9);
        assertEquals(836, figures.years().get(2).result(), 1e-9);
        assertEquals(140, figures.years().get(1).held(), 1e-9);
        assertEquals(figures.result(), figures.years().stream().mapToDouble(TryOutFigures.Year::result).sum(), 1e-9);
        assertEquals(0, figures.gain());
        assertEquals(0, figures.loss());
        assertTrue(Double.isNaN(figures.perLost()));
        assertEquals(0, figures.duration());
    }

    @Test void whatWorthTryingIsKeepsTheValueInUse() {
        SellRules rules = new SellRules(true, 6.5, 0, 0);
        assertEquals(List.of(0.0, 3.0, 5.0, 6.5, 8.0, 12.0, 20.0), rules.choices(SellRules.Limit.STOP));
        assertEquals(List.of(0.0, 5.0, 10.0, 15.0, 25.0, 40.0), rules.choices(SellRules.Limit.TARGET));
        assertEquals(new SellRules(true, 6.5, 0, 20), rules.with(SellRules.Limit.DAYS, 20));
        assertEquals(List.of(1.0, 0.0), rules.choices(SellRules.Limit.OWN_WAY));
        SellRules nothing = rules.with(SellRules.Limit.OWN_WAY, 0).with(SellRules.Limit.STOP, 0);
        assertTrue(nothing.never());
        for (SellRules.Limit limit : SellRules.Limit.values()) assertEquals(0, nothing.value(limit));
    }
}
