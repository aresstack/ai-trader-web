package com.aresstack.aitrader.adapter.demo.trading.cost;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.cost.SaleLeg;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.n;
import static com.aresstack.aitrader.adapter.demo.trading.cost.DemoCostCase.exit;
import static com.aresstack.aitrader.adapter.demo.trading.cost.DemoCostCase.leg;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Acceptance cases A01 to A15 and B07 on the synthetic reference position: 1,000 pieces bought at
 * 2.02 EUR; a sale from 1,000 EUR volume is free, a smaller one costs 3.90 EUR; the user's own
 * rule asks for more than 1,000 EUR.
 */
class CostAcceptanceTest {
    private static final List<SalePlanRequest.Leg> NONE = List.of();
    private static final List<SalePlanRequest.Leg> FIRST_HALF = List.of(leg("500", "2.12"));

    private final CostPlanning costs = TariffCostPlanning.on(TradingFixtures.tariff());

    private static void same(String expected, BigDecimal actual) {
        assertEquals(0, n(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    private static void same(String expected, Money actual) {
        same(expected, actual.amount());
    }

    private static void same(String expected, Optional<Money> actual) {
        same(expected, actual.orElseThrow().amount());
    }

    @Test void a01_openLimitIsPlannedNotRealised() {
        SalePlan plan = costs.planExit(exit(NONE, FIRST_HALF, null));
        SaleLeg leg = plan.legs().get(0);
        assertEquals(SaleLeg.State.PLANNED, leg.state());
        same("1060", leg.grossVolume());
        same("0", leg.realisedGross());
        same("0", plan.realisedGross());
        same("500", plan.remainingQuantity());
    }

    @Test void a02_fullExecutionRealisesFiftyAndLeavesHalf() {
        SalePlan plan = costs.planExit(exit(FIRST_HALF, NONE, "1.92"));
        same("50", plan.realisedGross());
        same("500", plan.remainingQuantity());
        SalePlan oneCentHigher = costs.planExit(exit(FIRST_HALF, NONE, "1.93"));
        same("5", oneCentHigher.remainderAtStress().orElseThrow().minus(plan.remainderAtStress().orElseThrow()));
        same("1025", plan.remainderAtBid());
    }

    @Test void a03_remainderExactlyAtThresholdMeetsTariffButNotThePersonalRule() {
        SalePlan plan = costs.planExit(exit(FIRST_HALF, List.of(leg("500", "2.00")), null));
        SaleLeg rest = plan.legs().get(1);
        same("1000", rest.grossVolume());
        assertEquals(Optional.of(true), rest.meetsTariff());
        assertEquals(Optional.of(false), rest.meetsPersonalTarget());
        assertTrue(Finding.contains(rest.findings(), Finding.Codes.BELOW_VOLUME_TARGET));
        same("40", plan.totalGross());
        same("40", plan.totalNet());
    }

    @Test void a04_remainderAtStressPriceGivesZeroGrossAndMinusFeeNet() {
        SalePlan plan = costs.planExit(exit(FIRST_HALF, List.of(leg("500", "1.92")), null));
        SaleLeg rest = plan.legs().get(1);
        same("960", rest.grossVolume());
        same("-40", rest.distanceToThreshold());
        same("0", plan.totalGross());
        same("3.90", rest.fee().total());
        same("-3.90", plan.totalNet());
    }

    @Test void a05_breakEvenOnTheCoarseGridIsOneStepAboveTheGrossPrice() {
        // The original cent grid, scaled like the prices of the synthetic case.
        SalePlanRequest request = exit(FIRST_HALF, NONE, null, null, PriceGrid.uniform("0.02"), TradingFixtures.NOW);
        BreakEven result = costs.breakEven(request, n("500"), Money.eur("960"));
        same("1.94", result.price().orElseThrow());
        same("6.10", result.surplus());
        same("-3.90", result.shortfallBelow());
        assertTrue(result.gridVerified());
    }

    @ParameterizedTest
    @CsvSource({"2.22,555", "2.42,605"})
    void a06_quarterSalesMissTheVolumeTarget(String price, String volume) {
        SaleLeg leg = costs.planExit(exit(NONE, List.of(leg("250", price)), null)).legs().get(0);
        same(volume, leg.grossVolume());
        assertEquals(Optional.of(false), leg.meetsTariff());
        assertEquals(Optional.of(false), leg.meetsPersonalTarget());
        assertTrue(Finding.contains(leg.findings(), Finding.Codes.BELOW_VOLUME_TARGET));
    }

    @ParameterizedTest
    @CsvSource({"2.12,1007,47.50,-5", "2.14,1016.50,57,4.50"})
    void a07_a08_unevenSplitKeepsBothSalesAboveTheThreshold(String limit, String firstVolume, String firstGross, String total) {
        SalePlan plan = costs.planExit(exit(NONE, List.of(leg("475", limit)), "1.92"));
        SaleLeg first = plan.legs().get(0);
        SaleLeg rest = plan.legs().get(1);
        same(firstVolume, first.grossVolume());
        same("1008", rest.grossVolume());
        assertEquals(SaleLeg.State.STRESS, rest.state());
        assertEquals(Optional.of(true), first.meetsPersonalTarget());
        assertEquals(Optional.of(true), rest.meetsPersonalTarget());
        same(firstGross, first.grossResult());
        same(total, plan.totalGross());
        same(total, plan.totalNet());
        assertTrue(plan.splitFeasible());
        same("0", plan.realisedGross());
    }

    @Test void a09_partialFillRealisesItsShareAndKeepsTheRestReserved() {
        SalePlan plan = costs.planExit(exit(List.of(leg("200", "2.12")), NONE, null));
        same("20", plan.realisedGross());
        same("800", plan.remainingQuantity());

        Holdings holdings = costs.holdings(DemoCostCase.account("800",
                TradingFixtures.sellOrder("S1", "500", "200", OrderLifecycleStatus.ACTIVE, false)), TradingFixtures.PRODUCT.instrumentId());
        assertEquals(Holdings.Status.RECONCILED, holdings.status());
        same("800", holdings.total());
        same("300", holdings.reserved());
        same("500", holdings.free().orElseThrow());

        // The tariff decides how a second execution of the same order is charged.
        FeeQuote second = costs.fee(DemoCostCase.feeRequest(OrderDraft.Side.SELL, "300", "2.12", TradingFixtures.NOW, 2));
        same("0", second.total());
        assertTrue(Finding.contains(second.notes(), "COST_PARTIAL_FILL"));
        FeeTariff silent = withPartialFills(FeeRule.PartialFillPolicy.UNKNOWN);
        assertEquals(FeeStatus.UNKNOWN, TariffCostPlanning.on(silent)
                .fee(DemoCostCase.feeRequest(OrderDraft.Side.SELL, "300", "2.12", TradingFixtures.NOW, 2)).status());
    }

    @Test void a10_emergencyExitBelowTheThresholdIsHintedNeverBlocked() {
        SalePlan plan = costs.planExit(exit(FIRST_HALF, List.of(leg("500", "1.86", OrderIntent.RISK_EXIT)), null));
        SaleLeg exit = plan.legs().get(1);
        same("930", exit.grossVolume());
        same("-30", plan.totalGross());
        Finding hint = exit.findings().stream().filter(finding -> finding.code().equals(Finding.Codes.BELOW_VOLUME_TARGET)).findFirst().orElseThrow();
        assertEquals(Finding.Severity.INFO, hint.severity());
        assertFalse(Finding.anyBlocks(exit.findings()));
        assertFalse(Finding.anyBlocks(plan.findings()));

        PlannedOrder sale = DemoCostCase.draft("D1", TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.SELL, "500", "1.86", OrderIntent.RISK_EXIT);
        Exposure verdict = costs.check(sale, DemoCostCase.account("500"), DemoCostCase.links(),
                new RiskLimits(Money.eur("1"), Money.eur("1"), null));
        assertFalse(Finding.anyBlocks(verdict.findings()));
    }

    @Test void a11_splitNeedsMorePiecesThanHeldAndBuysNothing() {
        SalePlan plan = costs.planExit(DemoCostCase.referenceExit());
        same("21", plan.missingQuantity());
        assertFalse(plan.splitFeasible());
        Finding conflict = plan.findings().stream().filter(finding -> finding.code().equals(Finding.Codes.SPLIT_IMPOSSIBLE)).findFirst().orElseThrow();
        assertTrue(conflict.message().contains("mindestens 500 Stück"), conflict.message());
        assertTrue(conflict.message().contains("mindestens 521"), conflict.message());
        assertTrue(conflict.message().contains("fehlen 21"), conflict.message());
        // The conflict in euros: keep the remainder above the threshold and the first sale misses its target by 2.10.
        assertTrue(conflict.message().contains("verfehlt das Ziel um 2,10 EUR"), conflict.message());
        assertTrue(conflict.message().contains("40,00 EUR unter der Schwelle (Gebühr 3,90 EUR)"), conflict.message());
        BigDecimal planned = plan.legs().stream().map(SaleLeg::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        same("1000", planned);
        assertEquals(2, plan.alternatives().size());
        same("100", plan.alternatives().get(0).totalNet());
        same("-100", plan.alternatives().get(1).totalGross());
        assertTrue(plan.targetGap().isEmpty());
    }

    @Test void a12_unverifiedOrExpiredTariffLeavesNetUnknownAndTheExitOpen() {
        CostPlanning unverified = TariffCostPlanning.on(TradingFixtures.tariff(VolumeOperator.GTE, false));
        SalePlan plan = unverified.planExit(exit(NONE, List.of(leg("500", "2.12", OrderIntent.RISK_EXIT)), null));
        SaleLeg leg = plan.legs().get(0);
        assertEquals(FeeStatus.UNKNOWN, leg.fee().status());
        assertTrue(leg.fee().total().isEmpty());
        assertTrue(leg.netResult().isEmpty());
        assertTrue(plan.totalNet().isEmpty());
        same("50", plan.totalGross());
        assertFalse(Finding.anyBlocks(leg.findings()));
        assertTrue(unverified.breakEven(exit(NONE, NONE, null), n("1000"), Money.eur("2020")).price().isEmpty());

        Instant afterPromotion = TradingFixtures.TARIFF_TO.plusDays(30).atTime(LocalTime.NOON).atZone(TradingFixtures.ZONE).toInstant();
        SalePlan expired = costs.planExit(exit(NONE, FIRST_HALF, null, null, TradingFixtures.centGrid(), afterPromotion));
        assertEquals(FeeStatus.UNKNOWN, expired.legs().get(0).fee().status());
        assertTrue(expired.totalNet().isEmpty());

        PlannedOrder sale = DemoCostCase.draft("D1", TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.SELL, "1000", "1.86", OrderIntent.RISK_EXIT);
        assertFalse(Finding.anyBlocks(unverified.check(sale, DemoCostCase.account("1000"), DemoCostCase.links(), RiskLimits.none()).findings()));
    }

    @Test void a13_fineGridFindsTheFirstCoveringStep() {
        SalePlanRequest request = exit(FIRST_HALF, NONE, null, null, PriceGrid.uniform("0.002"), TradingFixtures.NOW);
        BreakEven result = costs.breakEven(request, n("500"), Money.eur("960"));
        same("1.928", result.price().orElseThrow());
        same("0.10", result.surplus());
        same("-0.90", result.shortfallBelow());
    }

    @Test void a14_cancelRequestFreesNothingUntilTheBrokerConfirms() {
        String product = TradingFixtures.PRODUCT.instrumentId();
        Holdings requested = costs.holdings(DemoCostCase.account("750",
                TradingFixtures.sellOrder("S1", "500", "250", OrderLifecycleStatus.ACTIVE, true)), product);
        same("750", requested.total());
        same("250", requested.reserved());
        same("500", requested.free().orElseThrow());

        Holdings cancelled = costs.holdings(DemoCostCase.account("750",
                TradingFixtures.sellOrder("S1", "500", "250", OrderLifecycleStatus.CANCELED, false)), product);
        same("0", cancelled.reserved());
        same("750", cancelled.free().orElseThrow());
    }

    @Test void a15_thresholdOnTheLastValidDayAndTheDayAfter() {
        Instant lastDay = TradingFixtures.TARIFF_TO.atTime(LocalTime.of(23, 30)).atZone(TradingFixtures.ZONE).toInstant();
        Instant nextDay = TradingFixtures.TARIFF_TO.plusDays(1).atTime(LocalTime.of(0, 30)).atZone(TradingFixtures.ZONE).toInstant();
        same("0", costs.fee(DemoCostCase.feeRequest(OrderDraft.Side.SELL, "500", "2.00", lastDay, 1)).total());
        CostPlanning strict = TariffCostPlanning.on(TradingFixtures.tariff(VolumeOperator.GT, true));
        same("3.90", strict.fee(DemoCostCase.feeRequest(OrderDraft.Side.SELL, "500", "2.00", lastDay, 1)).total());
        FeeQuote after = costs.fee(DemoCostCase.feeRequest(OrderDraft.Side.SELL, "500", "2.00", nextDay, 1));
        assertEquals(FeeStatus.UNKNOWN, after.status());
        assertTrue(after.total().isEmpty());
    }

    @Test void b07_buyBeyondTheLimitPerUnderlyingIsRefusedWhileSalesStayOpen() {
        // 1,500 EUR held in the first product, a working buy of 300 EUR in the second, a draft of 400 EUR more.
        CostPlanning priced = new TariffCostPlanning(TradingFixtures::tariff, order -> Optional.of(n("2.00")));
        AccountState account = DemoCostCase.account(TradeActivity.OrderState.CURRENT,
                List.of(DemoCostCase.position(TradingFixtures.PRODUCT, "750", "2.00")),
                DemoCostCase.buyOrder("B1", TradingFixtures.SECOND_PRODUCT, "150", "0"));
        RiskLimits limits = new RiskLimits(Money.eur("2000"), null, null);

        PlannedOrder buy = DemoCostCase.draft("D1", DemoCostCase.SECOND_LISTING, OrderDraft.Side.BUY, "200", "2.00", OrderIntent.ENTRY);
        Exposure exposure = priced.check(buy, account, DemoCostCase.links(), limits);
        assertEquals(Optional.of(TradingFixtures.UNDERLYING_ID), exposure.underlying());
        same("1500", exposure.held());
        same("300", exposure.reservedBuys());
        same("400", exposure.draft());
        same("2200", exposure.total());
        assertFalse(exposure.buyAllowed());
        assertTrue(Finding.contains(exposure.findings(), Finding.Codes.CONCENTRATION_LIMIT));

        PlannedOrder sale = DemoCostCase.draft("D2", TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.SELL, "750", "1.90", OrderIntent.MANUAL_EXIT);
        assertFalse(Finding.anyBlocks(priced.check(sale, account, DemoCostCase.links(), limits).findings()));

        // A smaller draft that stays inside the limit passes.
        PlannedOrder small = DemoCostCase.draft("D3", DemoCostCase.SECOND_LISTING, OrderDraft.Side.BUY, "100", "2.00", OrderIntent.ENTRY);
        assertTrue(priced.check(small, account, DemoCostCase.links(), limits).buyAllowed());
    }

    private static FeeTariff withPartialFills(FeeRule.PartialFillPolicy policy) {
        FeeTariff base = TradingFixtures.tariff();
        List<FeeRule> rules = base.rules().stream().map(rule -> new FeeRule(rule.id(), rule.broker(), rule.depotModel(), rule.venue(),
                rule.issuer(), rule.productGroup(), rule.side(), rule.orderType(), rule.validFrom(), rule.validTo(), rule.currency(),
                rule.minVolume(), rule.operator(), rule.basis(), rule.feeSchedule(), rule.thirdPartyCosts(), policy, rule.source(),
                rule.checkedAt())).toList();
        return new FeeTariff(base.version(), base.zone(), rules, base.source(), base.verified());
    }
}
