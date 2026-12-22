package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rules of the cost planning beyond the acceptance cases, on a synthetic tariff. */
class TariffCostPlanningTest {
    private static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final AccountId ACCOUNT = new AccountId("TEST-DEPOT");
    private static final Listing LISTING = new Listing(new ListingId("TEST-P1.TEST-X"), "TEST-P1", "TEST-X", "Testplatz", "EUR", BigDecimal.ONE);
    private static final Listing OTHER = new Listing(new ListingId("TEST-P2.TEST-X"), "TEST-P2", "TEST-X", "Testplatz", "EUR", BigDecimal.ONE);
    private static final UnderlyingId UNDERLYING = new UnderlyingId("TEST-UL");

    private static BigDecimal n(String value) {
        return new BigDecimal(value);
    }

    private static void same(String expected, BigDecimal actual) {
        assertEquals(0, n(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    private static FeeRule rule(String id, String venue, String issuer, OrderDraft.Side side, String minVolume, FeeSchedule schedule) {
        return new FeeRule(id, "test-broker", "", venue, issuer, "", side, null, LocalDate.of(2026, 1, 1), null, "EUR",
                minVolume == null ? null : n(minVolume), minVolume == null ? null : VolumeOperator.GTE, FeeRule.Basis.ORDER_VOLUME, schedule,
                BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Test", NOW);
    }

    /** Free from 1,000 EUR, else 3.90 EUR; buys 0.25 % with at least 4.90 and at most 59.90 EUR. */
    private static FeeTariff tariff() {
        return new FeeTariff("test-1", ZONE, List.of(
                rule("sell-free", "TEST-X", "Test Emittent", OrderDraft.Side.SELL, "1000", FeeSchedule.free()),
                rule("sell-small", "TEST-X", "Test Emittent", OrderDraft.Side.SELL, null, FeeSchedule.fixed("3.90")),
                rule("buy", "", "", OrderDraft.Side.BUY, null, new FeeSchedule(null, n("0.25"), n("4.90"), n("59.90")))), "Test", true);
    }

    private static FeeRequest request(OrderDraft.Side side, String issuer, String volume) {
        return new FeeRequest("", "", "TEST-X", issuer, "", side, OrderDraft.Type.LIMIT, BigDecimal.ONE, Money.eur(volume), NOW, 1);
    }

    private static SalePlanRequest exit(String quantity, String cost, List<SalePlanRequest.Leg> planned, PriceGrid grid) {
        return new SalePlanRequest(LISTING, "Test Emittent", "", List.of(new FifoLots.Lot("L1", NOW, n(quantity), n(cost))), List.of(), planned,
                null, Sourced.of(n("2.00"), NOW, "Test", DataQuality.FIXTURE), null, null, null, null, null, grid, NOW);
    }

    private final CostPlanning costs = TariffCostPlanning.on(tariff());

    // ── Tariff selection ────────────────────────────────────────

    @ParameterizedTest
    @CsvSource({"1000,4.90", "10000,25.00", "50000,59.90"})
    void percentageFeeIsClampedToMinimumAndMaximum(String volume, String fee) {
        same(fee, costs.fee(request(OrderDraft.Side.BUY, "", volume)).total().orElseThrow().amount());
    }

    @Test void aMissingFactTheAnswerDependsOnLeavesTheFeeUnknown() {
        // Without the issuer nobody can tell whether the issuer's rules apply.
        FeeQuote quote = costs.fee(request(OrderDraft.Side.SELL, "", "2000"));
        assertEquals(FeeStatus.UNKNOWN, quote.status());
        assertTrue(Finding.contains(quote.notes(), Finding.Codes.FEE_UNKNOWN));
        // Another issuer is a fact: no rule applies.
        assertEquals(FeeStatus.UNKNOWN, costs.fee(request(OrderDraft.Side.SELL, "Anderer Emittent", "2000")).status());
        // The issuer's full legal name still matches the rule.
        same("0", costs.fee(request(OrderDraft.Side.SELL, "Test Emittent & Co. International", "2000")).total().orElseThrow().amount());
    }

    @Test void contradictingRulesOfEqualRankLeaveTheFeeUnknown() {
        FeeTariff twice = new FeeTariff("test-2", ZONE, List.of(
                rule("a", "TEST-X", "", OrderDraft.Side.SELL, null, FeeSchedule.fixed("3.90")),
                rule("b", "TEST-X", "", OrderDraft.Side.SELL, null, FeeSchedule.fixed("4.90"))), "Test", true);
        FeeQuote quote = TariffCostPlanning.on(twice).fee(request(OrderDraft.Side.SELL, "", "500"));
        assertEquals(FeeStatus.UNKNOWN, quote.status());
        assertTrue(quote.notes().get(0).message().contains("widersprechen"));
    }

    @Test void anotherCurrencyOrNoTariffIsUnknown() {
        FeeRequest dollars = new FeeRequest("", "", "TEST-X", "", "", OrderDraft.Side.BUY, null, BigDecimal.ONE, Money.of("1000", "USD"), NOW, 1);
        assertEquals(FeeStatus.UNKNOWN, costs.fee(dollars).status());
        assertEquals(FeeStatus.UNKNOWN, TariffCostPlanning.on(FeeTariff.none()).fee(request(OrderDraft.Side.BUY, "", "1000")).status());
    }

    @Test void aRuleMayNameTheVenueByIdOrByName() {
        FeeTariff named = new FeeTariff("test-3", ZONE, List.of(rule("a", "STU|Testplatz", "", OrderDraft.Side.SELL, null, FeeSchedule.fixed("1"))), "Test", true);
        SalePlan plan = TariffCostPlanning.on(named).planExit(exit("100", "100", List.of(new SalePlanRequest.Leg(n("100"), n("2.00"), null)), null));
        same("1", plan.legs().get(0).fee().total().orElseThrow().amount());
    }

    // ── Price grid and break-even ───────────────────────────────

    @Test void limitOffTheGridIsReportedAndNeverChanged() {
        PriceGrid grid = new PriceGrid(List.of(new PriceGrid.Step(BigDecimal.ZERO, n("0.001")), new PriceGrid.Step(BigDecimal.ONE, n("0.01"))));
        assertTrue(costs.checkLimit(n("1.06"), grid).isEmpty());
        assertTrue(costs.checkLimit(n("0.964"), grid).isEmpty());
        Finding off = costs.checkLimit(n("1.065"), grid).get(0);
        assertEquals(CostCodes.LIMIT_OFF_GRID, off.code());
        assertTrue(off.message().contains("1,06") && off.message().contains("1,07"), off.message());
        assertEquals(Finding.Codes.PRICE_GRID_UNKNOWN, costs.checkLimit(n("1.065"), PriceGrid.unknown()).get(0).code());

        SalePlan plan = costs.planExit(exit("1000", "1000", List.of(new SalePlanRequest.Leg(n("1000"), n("1.065"), null)), grid));
        same("1.065", plan.legs().get(0).price());
        assertTrue(Finding.contains(plan.legs().get(0).findings(), CostCodes.LIMIT_OFF_GRID));
    }

    @Test void breakEvenTakesTheFeeJumpAtTheThreshold() {
        // 998 EUR open cost on 500 pieces: at 2.00 the sale is free, below it costs 3.90.
        BreakEven result = costs.breakEven(exit("500", "998", List.of(), PriceGrid.uniform("0.01")), n("500"), Money.eur("998"));
        same("2.00", result.price().orElseThrow());
        same("2", result.surplus().orElseThrow().amount());
        same("-6.90", result.shortfallBelow().orElseThrow().amount());
        assertEquals("sell-free", result.fee().ruleId());
    }

    @Test void breakEvenCrossesIntoTheNextTickRange() {
        PriceGrid grid = new PriceGrid(List.of(new PriceGrid.Step(BigDecimal.ZERO, n("0.001")), new PriceGrid.Step(BigDecimal.ONE, n("0.01"))));
        // 100 pieces, 96.05 EUR open: 0.999 gives 99.90 - 3.90 = 96.00, the next valid price is 1.00.
        BreakEven result = costs.breakEven(exit("100", "96.05", List.of(), grid), n("100"), Money.eur("96.05"));
        same("1.00", result.price().orElseThrow());
        same("0.05", result.surplus().orElseThrow().amount());
        same("-0.05", result.shortfallBelow().orElseThrow().amount());
    }

    @Test void breakEvenWithoutGridIsMarkedUnverified() {
        BreakEven result = costs.breakEven(exit("500", "960", List.of(), null), n("500"), Money.eur("960"));
        assertFalse(result.gridVerified());
        same("1.928", result.price().orElseThrow());
        assertTrue(Finding.contains(result.findings(), Finding.Codes.PRICE_GRID_UNKNOWN));
    }

    // ── Exit plan ───────────────────────────────────────────────

    @Test void plannedSaleBeyondTheLotsBlocks() {
        SalePlan plan = costs.planExit(exit("100", "100", List.of(new SalePlanRequest.Leg(n("150"), n("2.00"), null)), null));
        assertTrue(Finding.anyBlocks(plan.legs().get(0).findings()));
        same("150", plan.legs().get(0).costBasis().amount());
    }

    @Test void targetOfTheFirstSaleCountsTheFee() {
        // 400 pieces at 2.10 against 2.00 cost give 40 gross, 36.10 after the fee of a sale below the threshold.
        SalePlanRequest request = new SalePlanRequest(LISTING, "Test Emittent", "", List.of(new FifoLots.Lot("L1", NOW, n("1000"), n("2000"))),
                List.of(), List.of(new SalePlanRequest.Leg(n("400"), n("2.10"), OrderIntent.PARTIAL_PROFIT)), null, null, null, null, null,
                Money.eur("40"), null, PriceGrid.uniform("0.01"), NOW);
        SalePlan plan = costs.planExit(request);
        same("3.90", plan.targetGap().orElseThrow().amount());
        assertTrue(Finding.contains(plan.findings(), CostCodes.TARGET_MISSED));
        assertTrue(plan.remainderAtBid().isEmpty(), "no bid, no market value");
    }

    @Test void safetyBufferIsShownSeparatelyFromThePersonalRule() {
        SalePlanRequest request = new SalePlanRequest(LISTING, "Test Emittent", "", List.of(new FifoLots.Lot("L1", NOW, n("1000"), n("2000"))),
                List.of(), List.of(new SalePlanRequest.Leg(n("505"), n("2.00"), null)), null, null, n("1000"), VolumeOperator.GT, n("25"), null,
                null, null, NOW);
        var leg = costs.planExit(request).legs().get(0);
        assertEquals(Optional.of(true), leg.meetsPersonalTarget());
        assertTrue(Finding.contains(leg.findings(), CostCodes.SAFETY_BUFFER));
        assertFalse(Finding.contains(leg.findings(), Finding.Codes.BELOW_VOLUME_TARGET));
    }

    // ── Entry sizing ────────────────────────────────────────────

    @Test void budgetBuysTheLargestQuantityAfterThePurchaseFee() {
        FeeRequest purchase = request(OrderDraft.Side.BUY, "", "0");
        EntrySizing sizing = costs.sizeEntry(LISTING, purchase, n("2.00"), Money.eur("1000"), BigDecimal.ONE, BigDecimal.ONE, null);
        // 497 pieces cost 994 + 4.90 = 998.90; 498 would cost 1000.90.
        same("497", sizing.maxQuantity());
        same("994", sizing.purchaseVolume().amount());
        same("4.90", sizing.purchaseFee().total().orElseThrow().amount());

        EntrySizing lots = costs.sizeEntry(LISTING, purchase, n("2.00"), Money.eur("1000"), n("100"), n("100"), null);
        same("400", lots.maxQuantity());
    }

    @Test void budgetTooSmallIsExplainedInEuros() {
        EntrySizing sizing = costs.sizeEntry(LISTING, request(OrderDraft.Side.BUY, "", "0"), n("2.00"), Money.eur("100"), n("100"), n("100"), null);
        same("0", sizing.maxQuantity());
        Finding finding = sizing.findings().stream().filter(f -> f.code().equals(CostCodes.BUDGET_TOO_SMALL)).findFirst().orElseThrow();
        assertTrue(finding.message().contains("es fehlen 104,90 EUR"), finding.message());
        assertFalse(finding.blocks());
    }

    @Test void plannedExitsArePricedForTheFinancedQuantityWithThePurchaseFeeInTheCost() {
        SalePlanRequest exits = new SalePlanRequest(LISTING, "Test Emittent", "", List.of(), List.of(),
                List.of(new SalePlanRequest.Leg(n("497"), n("2.20"), OrderIntent.PROFIT_TARGET)), null, null, null, null, null, null, null, null, NOW);
        EntrySizing sizing = costs.sizeEntry(LISTING, request(OrderDraft.Side.BUY, "", "0"), n("2.00"), Money.eur("1000"), null, null, exits);
        SalePlan plan = sizing.exitPreview().orElseThrow();
        // 497 x 2.20 = 1093.40 is free of charge; the cost is 994 + 4.90.
        same("94.50", plan.totalNet().orElseThrow().amount());
        same("0", plan.remainingQuantity());
    }

    // ── Holdings ────────────────────────────────────────────────

    private static AccountState account(boolean positionsKnown, TradeActivity.OrderState orderState, String held, BrokerOrderState... orders) {
        return new AccountState(ACCOUNT, positionsKnown, List.of(new AccountPosition("TEST-P1", n(held), n("2.00"), null)), orderState,
                List.of(orders), NOW, 1);
    }

    private static BrokerOrderState order(String id, String instrument, OrderDraft.Side side, String quantity, String executed, OrderLifecycleStatus status) {
        return new BrokerOrderState(id, instrument, side, quantity == null ? null : n(quantity), executed == null ? null : n(executed), status, false);
    }

    @Test void nothingIsFreeUnlessPositionsAndOrdersAreCurrent() {
        BrokerOrderState sell = order("S1", "TEST-P1", OrderDraft.Side.SELL, "300", "0", OrderLifecycleStatus.ACTIVE);
        Holdings stale = costs.holdings(account(true, TradeActivity.OrderState.STALE, "1000", sell), "TEST-P1");
        assertEquals(Holdings.Status.STALE, stale.status());
        assertTrue(stale.free().isEmpty());
        same("1000", stale.total());

        assertEquals(Holdings.Status.UNAVAILABLE, costs.holdings(account(false, TradeActivity.OrderState.CURRENT, "1000"), "TEST-P1").status());
        assertEquals(Holdings.Status.UNAVAILABLE, costs.holdings(AccountState.none(1), "TEST-P1").status());
        assertTrue(costs.holdings(account(true, TradeActivity.OrderState.UNAVAILABLE, "1000"), "TEST-P1").free().isEmpty());

        Holdings flat = costs.holdings(account(true, TradeActivity.OrderState.CURRENT, "1000"), "TEST-OTHER");
        assertTrue(flat.confirmedFlat());
    }

    @Test void unclearOrContradictingOrdersAreAConflictThatNamesTheOrder() {
        Holdings unclear = costs.holdings(account(true, TradeActivity.OrderState.CURRENT, "1000",
                order("S7", "TEST-P1", OrderDraft.Side.SELL, "300", "0", OrderLifecycleStatus.UNKNOWN)), "TEST-P1");
        assertEquals(Holdings.Status.CONFLICT, unclear.status());
        assertTrue(unclear.note().contains("S7"));
        assertTrue(unclear.free().isEmpty());

        Holdings oversold = costs.holdings(account(true, TradeActivity.OrderState.CURRENT, "200",
                order("S8", "TEST-P1", OrderDraft.Side.SELL, "300", "0", OrderLifecycleStatus.ACTIVE)), "TEST-P1");
        assertEquals(Holdings.Status.CONFLICT, oversold.status());

        // Buy orders and final sell orders reserve nothing.
        Holdings clean = costs.holdings(account(true, TradeActivity.OrderState.CURRENT, "1000",
                order("B1", "TEST-P1", OrderDraft.Side.BUY, "300", "0", OrderLifecycleStatus.ACTIVE),
                order("S9", "TEST-P1", OrderDraft.Side.SELL, "300", "300", OrderLifecycleStatus.FILLED)), "TEST-P1");
        same("1000", clean.free().orElseThrow());
    }

    // ── Limits per underlying ───────────────────────────────────

    private static PlannedOrder draft(Listing listing, OrderDraft.Side side, String quantity, String limit, OrderIntent intent) {
        return new PlannedOrder("D", null, ACCOUNT, new OrderDraft(listing, side, OrderDraft.Type.LIMIT, n(quantity), n(limit), null, null),
                intent, TradingMode.DEMO, "test", NOW);
    }

    private static UnderlyingLink unique(String instrument) {
        return UnderlyingLink.unique(new InstrumentRef(instrument, "", "", ""), UNDERLYING, new InstrumentRef("TEST-UL-I", "", "", ""), "Test");
    }

    private static final RiskLimits HARD = new RiskLimits(Money.eur("3000"), Money.eur("500"), null);

    @Test void saleOfReservedPiecesIsTheOnlyThingThatBlocksASale() {
        AccountState state = account(true, TradeActivity.OrderState.CURRENT, "1000",
                order("S1", "TEST-P1", OrderDraft.Side.SELL, "600", "0", OrderLifecycleStatus.ACTIVE));
        Exposure tooMany = costs.check(draft(LISTING, OrderDraft.Side.SELL, "500", "1.80", OrderIntent.RISK_EXIT), state, List.of(unique("TEST-P1")), HARD);
        assertTrue(Finding.contains(tooMany.findings(), Finding.Codes.OVERSELL));
        assertTrue(Finding.anyBlocks(tooMany.findings()));
        Exposure fits = costs.check(draft(LISTING, OrderDraft.Side.SELL, "400", "1.80", OrderIntent.RISK_EXIT), state, List.of(unique("TEST-P1")), HARD);
        assertTrue(fits.findings().isEmpty());

        // Without reliable holdings a sale is warned about, never refused.
        AccountState stale = account(true, TradeActivity.OrderState.STALE, "1000");
        Exposure warned = costs.check(draft(LISTING, OrderDraft.Side.SELL, "400", "1.80", OrderIntent.RISK_EXIT), stale, List.of(), HARD);
        assertTrue(Finding.contains(warned.findings(), Finding.Codes.HOLDINGS_UNRELIABLE));
        assertFalse(Finding.anyBlocks(warned.findings()));
    }

    @Test void buyIsRefusedWhenTheHardLimitCannotBeChecked() {
        AccountState state = account(true, TradeActivity.OrderState.CURRENT, "1000");
        PlannedOrder buy = draft(OTHER, OrderDraft.Side.BUY, "100", "2.00", OrderIntent.ENTRY);

        // Underlying of the draft unknown: no automatic release.
        Exposure unknown = costs.check(buy, state, List.of(unique("TEST-P1")), HARD);
        assertFalse(unknown.buyAllowed());
        assertTrue(Finding.contains(unknown.findings(), Finding.Codes.UNDERLYING_AMBIGUOUS));
        // The same without a hard limit only warns.
        assertTrue(costs.check(buy, state, List.of(unique("TEST-P1")), RiskLimits.none()).buyAllowed());

        // A working buy order whose value nobody knows.
        AccountState withOrder = account(true, TradeActivity.OrderState.CURRENT, "1000",
                order("B1", "TEST-P2", OrderDraft.Side.BUY, "100", "0", OrderLifecycleStatus.ACTIVE));
        Exposure unvalued = costs.check(buy, withOrder, List.of(unique("TEST-P1"), unique("TEST-P2")), HARD);
        assertFalse(unvalued.buyAllowed());
        assertTrue(Finding.contains(unvalued.findings(), Finding.Codes.DATA_MISSING));

        // Stale account data.
        Exposure stale = costs.check(buy, account(true, TradeActivity.OrderState.STALE, "1000"), List.of(unique("TEST-P1"), unique("TEST-P2")), HARD);
        assertFalse(stale.buyAllowed());
    }

    @Test void buyInsideTheLimitPassesAndTheGuideValuePerPlanOnlyWarns() {
        AccountState state = account(true, TradeActivity.OrderState.CURRENT, "1000");
        List<UnderlyingLink> links = List.of(unique("TEST-P1"), unique("TEST-P2"));
        Exposure inside = costs.check(draft(OTHER, OrderDraft.Side.BUY, "400", "2.00", OrderIntent.ENTRY), state, links, HARD);
        same("2000", inside.held().amount());
        same("2800", inside.total().amount());
        assertTrue(inside.buyAllowed());
        assertTrue(Finding.contains(inside.findings(), CostCodes.PLAN_STAKE));

        Exposure beyond = costs.check(draft(OTHER, OrderDraft.Side.BUY, "501", "2.00", OrderIntent.ENTRY), state, links, HARD);
        assertFalse(beyond.buyAllowed());
        Finding limit = beyond.findings().stream().filter(f -> f.code().equals(Finding.Codes.CONCENTRATION_LIMIT)).findFirst().orElseThrow();
        assertTrue(limit.message().contains("um 2,00 EUR"), limit.message());
    }

    // ── Unknown stays unknown ───────────────────────────────────

    @Test void rulesThatDifferOnlyInTheirBasisContradict() {
        FeeSchedule onePercent = new FeeSchedule(null, n("1"), null, null);
        FeeRule onVolume = rule("a", "TEST-X", "", OrderDraft.Side.SELL, null, onePercent);
        FeeRule onNothing = new FeeRule("b", "test-broker", "", "TEST-X", "", "", OrderDraft.Side.SELL, null, LocalDate.of(2026, 1, 1), null, "EUR",
                null, null, FeeRule.Basis.NONE, onePercent, BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Test", NOW);
        FeeTariff tariff = new FeeTariff("test-4", ZONE, List.of(onNothing, onVolume), "Test", true);
        assertEquals(FeeStatus.UNKNOWN, TariffCostPlanning.on(tariff).fee(request(OrderDraft.Side.SELL, "", "1000")).status());
    }

    @Test void breakEvenLooksBeyondAPriceRangeWithoutRule() {
        // Only sales from 1,000 EUR are priced; below, the fee is unknown.
        FeeTariff fromThreshold = new FeeTariff("test-5", ZONE, List.of(
                rule("sell-free", "TEST-X", "Test Emittent", OrderDraft.Side.SELL, "1000", FeeSchedule.free())), "Test", true);
        BreakEven result = TariffCostPlanning.on(fromThreshold).breakEven(exit("500", "990", List.of(), PriceGrid.uniform("0.01")), n("500"), Money.eur("990"));
        same("2.00", result.price().orElseThrow());
        same("10", result.surplus().orElseThrow().amount());
        assertTrue(result.shortfallBelow().isEmpty());
        assertTrue(Finding.contains(result.findings(), Finding.Codes.FEE_UNKNOWN));
    }

    @Test void splitStaysInfeasibleWhenTheTargetCannotBeReachedAtTheLimit() {
        SalePlanRequest request = new SalePlanRequest(LISTING, "Test Emittent", "", List.of(new FifoLots.Lot("L1", NOW, n("100"), n("200"))),
                List.of(), List.of(new SalePlanRequest.Leg(n("50"), n("1.00"), null)), n("1.00"), null, n("1000"), VolumeOperator.GTE, null,
                Money.eur("10"), null, null, NOW);
        SalePlan plan = costs.planExit(request);
        assertFalse(plan.splitFeasible());
        same("1900", plan.missingQuantity());
        Finding conflict = plan.findings().stream().filter(f -> f.code().equals(Finding.Codes.SPLIT_IMPOSSIBLE)).findFirst().orElseThrow();
        assertTrue(conflict.message().contains("mit keiner Stückzahl erreichbar"), conflict.message());
        assertEquals(2, plan.alternatives().size());
    }

    @Test void entrySizeReachesTheBoundaryForTinyPrices() {
        EntrySizing sizing = costs.sizeEntry(LISTING, request(OrderDraft.Side.BUY, "", "0"), n("0.0001"), Money.eur("1000000"), null, null, null);
        // Fee is capped at 59.90, so 999,940.10 EUR buy 9,999,401,000 pieces.
        same("9999401000", sizing.maxQuantity());
    }

    @Test void unknownPurchaseFeeKeepsTheExitNetUnknown() {
        FeeTariff salesOnly = new FeeTariff("test-6", ZONE, List.of(
                rule("sell", "TEST-X", "Test Emittent", OrderDraft.Side.SELL, null, FeeSchedule.free())), "Test", true);
        SalePlanRequest exits = new SalePlanRequest(LISTING, "Test Emittent", "", List.of(), List.of(),
                List.of(new SalePlanRequest.Leg(n("500"), n("3.00"), OrderIntent.PROFIT_TARGET)), null, null, null, null, null, Money.eur("600"), null, null, NOW);
        EntrySizing sizing = TariffCostPlanning.on(salesOnly).sizeEntry(LISTING, request(OrderDraft.Side.BUY, "", "0"), n("2.00"), Money.eur("1000"), null, null, exits);
        same("500", sizing.maxQuantity());
        SalePlan plan = sizing.exitPreview().orElseThrow();
        same("500", plan.totalGross().amount());
        assertTrue(plan.totalNet().isEmpty());
        assertTrue(plan.targetGap().isEmpty());
        assertTrue(plan.legs().get(0).netResult().isEmpty());
        assertTrue(Finding.contains(plan.findings(), Finding.Codes.FEE_UNKNOWN));
    }

    @Test void unidentifiedOrderWithUnknownStatusIsAConflict() {
        Holdings holdings = costs.holdings(account(true, TradeActivity.OrderState.CURRENT, "500",
                order("S5", null, OrderDraft.Side.SELL, "500", null, OrderLifecycleStatus.UNKNOWN)), "TEST-P1");
        assertEquals(Holdings.Status.CONFLICT, holdings.status());
        assertTrue(holdings.free().isEmpty());
    }
}
