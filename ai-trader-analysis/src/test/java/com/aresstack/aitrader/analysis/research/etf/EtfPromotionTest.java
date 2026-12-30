package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.analysis.TestRates;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison;
import com.aresstack.aitrader.domain.research.etf.EtfSpecial;
import com.aresstack.aitrader.domain.research.etf.PromotionCheck;
import com.aresstack.aitrader.domain.research.etf.PromotionCheck.Outcome;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * T10: volume threshold, venue, depot model, period and side of an ETF promotion are checked one
 * by one. The promotion and the tariff are synthetic.
 */
class EtfPromotionTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static PromotionCheck check(Listing listing, OrderDraft.Side side, String volume, String depot, Instant at) {
        return EtfPromotions.check(List.of(special()), WORLD_ACC, listing, side, EtfSpecial.Execution.SINGLE_ORDER, Money.eur(volume), depot, at, BERLIN);
    }

    private static void assertOnlyObstacle(PromotionCheck check, String condition) {
        assertFalse(check.applies());
        assertEquals(List.of(condition), check.obstacles().stream().map(PromotionCheck.Condition::name).toList());
    }

    @Test void theThresholdIsMetFromExactlyOneThousand() {
        assertOnlyObstacle(check(TRADEGATE, OrderDraft.Side.BUY, "999.99", "STANDARD", NOW), PromotionCheck.VOLUME);
        assertTrue(check(TRADEGATE, OrderDraft.Side.BUY, "1000.00", "STANDARD", NOW).applies());
        assertTrue(check(TRADEGATE, OrderDraft.Side.BUY, "1000.01", "STANDARD", NOW).applies());
    }

    @Test void anotherVenueDoesNotTakePart() {
        assertOnlyObstacle(check(XETRA, OrderDraft.Side.BUY, "1500", "STANDARD", NOW), PromotionCheck.VENUE);
    }

    @Test void anExcludedDepotModelDoesNotTakePartAndAnUnstatedOneStaysOpen() {
        assertOnlyObstacle(check(TRADEGATE, OrderDraft.Side.BUY, "1500", "Junior", NOW), PromotionCheck.DEPOT);
        PromotionCheck unstated = check(TRADEGATE, OrderDraft.Side.BUY, "1500", "", NOW);
        assertFalse(unstated.applies(), "an open condition never grants the promotion");
        assertEquals(Outcome.UNKNOWN, unstated.condition(PromotionCheck.DEPOT).orElseThrow().outcome());
    }

    @Test void theLastDayCountsAndTheDayAfterDoesNot() {
        assertTrue(check(TRADEGATE, OrderDraft.Side.BUY, "1500", "STANDARD", Instant.parse("2026-12-31T22:59:00Z")).applies(), "23:59 in Berlin");
        PromotionCheck expired = check(TRADEGATE, OrderDraft.Side.BUY, "1500", "STANDARD", Instant.parse("2026-12-31T23:00:00Z"));
        assertOnlyObstacle(expired, PromotionCheck.PERIOD);
        assertTrue(expired.summary().contains("abgelaufen"), expired.summary());
    }

    @Test void theSaleAndASavingsPlanAreNotCovered() {
        assertOnlyObstacle(check(TRADEGATE, OrderDraft.Side.SELL, "1500", "STANDARD", NOW), PromotionCheck.SIDE);
        PromotionCheck plan = EtfPromotions.check(List.of(special()), WORLD_ACC, TRADEGATE, OrderDraft.Side.BUY, EtfSpecial.Execution.SAVINGS_PLAN,
                Money.eur("1500"), "STANDARD", NOW, BERLIN);
        assertOnlyObstacle(plan, PromotionCheck.EXECUTION);
    }

    @Test void anotherProductAndUnconfirmedTermsDoNotTakePart() {
        PromotionCheck other = EtfPromotions.check(List.of(special()), WORLD_EX_USA, TRADEGATE, OrderDraft.Side.BUY, EtfSpecial.Execution.SINGLE_ORDER,
                Money.eur("1500"), "STANDARD", NOW, BERLIN);
        assertFalse(other.applies());
        assertTrue(other.special().isEmpty());

        EtfSpecial s = special();
        EtfSpecial unconfirmed = new EtfSpecial(s.id(), s.label(), s.isins(), s.venues(), s.sides(), s.execution(), s.minVolume(), s.operator(),
                s.currency(), s.validFrom(), s.validTo(), s.eligibleDepotModels(), s.excludedDepotModels(), s.fee(), s.thirdPartyCosts(), s.source(), null);
        PromotionCheck check = EtfPromotions.check(List.of(unconfirmed), WORLD_ACC, TRADEGATE, OrderDraft.Side.BUY, EtfSpecial.Execution.SINGLE_ORDER,
                Money.eur("1500"), "STANDARD", NOW, BERLIN);
        assertOnlyObstacle(check, PromotionCheck.VERIFIED);
    }

    private static EtfCostComparison compare(Listing listing, String ask, String budget, String depot) {
        EtfTradeCosts costs = new EtfTradeCosts(costs(request -> flat("12.40")), () -> List.of(special()));
        return costs.compare(new EtfTradeCosts.Request(product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), listing, new BigDecimal(ask),
                new BigDecimal(ask).subtract(new BigDecimal("0.10")), Money.eur(budget), List.of(), PriceGrid.uniform("0.01"), "comdirect", depot, NOW, null, null, null));
    }

    @Test void thePurchaseIsFreeOnlyWhenEveryConditionHolds() {
        EtfCostComparison atThreshold = compare(TRADEGATE, "100.00", "1000.00", "STANDARD");
        assertEquals(0, new BigDecimal("10").compareTo(atThreshold.quantity()));
        assertEquals(0, atThreshold.purchaseFee().total().orElseThrow().amount().signum(), "1,000.00 EUR meets the threshold");
        assertTrue(atThreshold.purchasePromotion().applies());

        EtfCostComparison below = compare(TRADEGATE, "100.00", "999.99", "STANDARD");
        assertEquals(0, new BigDecimal("9").compareTo(below.quantity()));
        assertTrue(Money.eur("12.40").sameValue(below.purchaseFee().total().orElseThrow()), "999.99 EUR buys 9 pieces at the regular fee");
        assertFalse(below.purchasePromotion().applies());

        assertTrue(Money.eur("12.40").sameValue(compare(XETRA, "100.00", "2000.00", "STANDARD").purchaseFee().total().orElseThrow()), "wrong venue");
        assertTrue(Money.eur("12.40").sameValue(compare(TRADEGATE, "100.00", "2000.00", "JUNIOR").purchaseFee().total().orElseThrow()), "excluded depot model");
    }

    @Test void thePurchasePromotionIsNotCarriedOverToTheSale() {
        EtfCostComparison comparison = compare(TRADEGATE, "100.00", "2000.00", "STANDARD");
        assertEquals(0, comparison.purchaseFee().total().orElseThrow().amount().signum());
        assertTrue(Money.eur("12.40").sameValue(comparison.saleFeeNow().total().orElseThrow()), "the sale pays the regular fee");
        assertFalse(comparison.salePromotion().applies());
        assertTrue(comparison.findings().stream().anyMatch(finding -> finding.code().equals(EtfTradeCosts.PROMOTION_PURCHASE_ONLY)));
    }

    @Test void aFeeThatFallsAtTheThresholdStillFindsTheLargestQuantity() {
        // 99 pieces cost 990 + 12.40 and exceed the budget; 100 pieces reach the threshold and are free.
        EtfCostComparison comparison = compare(TRADEGATE, "10.00", "1000.00", "STANDARD");
        assertEquals(0, new BigDecimal("100").compareTo(comparison.quantity()));
        assertTrue(Money.eur("0").sameValue(comparison.remainingBudget().orElseThrow()));
    }

    @Test void theQuantityFromWhichThePromotionWouldApplyIsNamedWhenTheBudgetIsTooSmall() {
        EtfCostComparison comparison = compare(TRADEGATE, "300.00", "1100.00", "STANDARD");
        assertEquals(0, new BigDecimal("3").compareTo(comparison.quantity()));
        assertTrue(comparison.findings().stream().anyMatch(finding -> finding.code().equals(EtfTradeCosts.PROMOTION_THRESHOLD)
                && finding.message().contains("4 Stück")), comparison.findings().toString());
    }

    @Test void theThresholdInEurosIsComparedWithAVolumeInDollars() {
        var rates = TestRates.constant(Clock.fixed(NOW, BERLIN), "USD", 1.25);
        PromotionCheck met = EtfPromotions.check(List.of(special()), WORLD_ACC, TRADEGATE, OrderDraft.Side.BUY, EtfSpecial.Execution.SINGLE_ORDER,
                Money.of("1250", "USD"), "STANDARD", NOW, BERLIN, rates);
        assertTrue(met.applies(), "1,250 dollars are 1,000 euros");
        PromotionCheck below = EtfPromotions.check(List.of(special()), WORLD_ACC, TRADEGATE, OrderDraft.Side.BUY, EtfSpecial.Execution.SINGLE_ORDER,
                Money.of("1249", "USD"), "STANDARD", NOW, BERLIN, rates);
        assertOnlyObstacle(below, PromotionCheck.VOLUME);
        PromotionCheck open = EtfPromotions.check(List.of(special()), WORLD_ACC, TRADEGATE, OrderDraft.Side.BUY, EtfSpecial.Execution.SINGLE_ORDER,
                Money.of("1250", "USD"), "STANDARD", NOW, BERLIN);
        assertEquals(Outcome.UNKNOWN, open.condition(PromotionCheck.VOLUME).orElseThrow().outcome(), "without a rate nothing is claimed");
    }

    @Test void theQuantityForThePromotionIsNamedForAVenueInDollars() {
        Listing dollars = new Listing(new ListingId("DEMO-USD"), "DEMO-1", "TGT", "Tradegate", "USD", BigDecimal.ONE);
        var costs = new EtfTradeCosts(costs(request -> flat("12.40")), () -> List.of(special()), TestRates.constant(Clock.fixed(NOW, BERLIN), "USD", 1.25));
        EtfCostComparison comparison = costs.compare(new EtfTradeCosts.Request(product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), dollars,
                new BigDecimal("375.00"), new BigDecimal("374.90"), Money.eur("1100"), List.of(), PriceGrid.uniform("0.01"), "comdirect", "STANDARD", NOW, null, null, null));
        assertEquals(0, new BigDecimal("3").compareTo(comparison.quantity()), "a piece costs 300 euros");
        assertTrue(comparison.findings().stream().anyMatch(finding -> finding.code().equals(EtfTradeCosts.PROMOTION_THRESHOLD)
                && finding.message().contains("4 Stück") && finding.message().contains("1200.00 EUR")), comparison.findings().toString());
    }

    @Test void anUnknownTariffLeavesTheFeeOpenAndNeverFree() {
        EtfTradeCosts costs = new EtfTradeCosts(costs(request -> com.aresstack.aitrader.domain.trading.cost.FeeQuote.unknown("", "Tarif nicht geprüft.")), List::of);
        EtfCostComparison comparison = costs.compare(new EtfTradeCosts.Request(product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), TRADEGATE,
                new BigDecimal("100.00"), new BigDecimal("99.90"), Money.eur("2000"), List.of(new BigDecimal("10")), PriceGrid.uniform("0.01"),
                "comdirect", "", NOW, null, null, null));
        assertEquals(FeeStatus.UNKNOWN, comparison.purchaseFee().status());
        assertTrue(comparison.outlay().isEmpty());
        assertTrue(comparison.immediateExit().isEmpty());
        assertTrue(comparison.breakEven().bid().isEmpty());
        assertTrue(comparison.targets().get(0).bid().isEmpty());
        assertEquals(0, new BigDecimal("20").compareTo(comparison.quantity()), "the quantity the ask alone allows, marked as open");
    }
}
