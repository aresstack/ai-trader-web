package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.strategy.StrategyModule;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.RunStore;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.ShadowPosition;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The signal comes from the underlying, the order goes into the product: the band reversion rule
 * of the strategy package confirms on the underlying's 15-minute bars, the replay buys the demo
 * discount call at the product's next price, pays the demo tariff and lets the exit rules read
 * the product's bars. All modules are the real ones.
 */
class ProductExecutionTest {
    private static final String UNDERLYING = TradingFixtures.UNDERLYING_LISTING.id().value();
    private static final String PRODUCT = TradingFixtures.PRODUCT_LISTING.id().value();
    /** The entry confirms with the close of bar 21, so the purchase fills at the open of the product's bar 22. */
    private static final int ENTRY_BAR = 22;

    private final TestMarket market = new TestMarket();
    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO,
            Clock.fixed(StrategyFixtures.START.plus(Duration.ofDays(2)), TradingFixtures.ZONE));
    private final CostPlanning costs = CostModule.create(environment, TradingFixtures::tariff);
    private final StrategyAnalysis strategies = StrategyModule.create(environment, new Ta4jIndicatorEngine());
    private Evaluation evaluation;

    @BeforeEach void wire() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Typ", "Discount Call");
        fields.put("Basiswert", TradingFixtures.UNDERLYING.name());
        fields.put("Basispreis", "90,00 EUR");
        fields.put("Cap", "110,00 EUR");
        fields.put("Bezugsverhältnis", "0,1");
        fields.put("Bewertungstag", "19.06.2026");
        fields.put("Währung", "EUR");
        fields.put("Emittent", TradingFixtures.ISSUER);
        market.sheet(new ProductSheet(TradingFixtures.PRODUCT, fields, TradingFixtures.SOURCE, "", TradingFixtures.NOW));
        evaluation = new ReplayEvaluation(environment, RunStore.inMemory(), market, costs, DerivativeModule.create(environment, costs),
                strategies, TradePlans.unavailable("test"), TradeHistory.unavailable("test"));
    }

    /** The underlying after the signal: {@code after} rows follow the band reversion pattern. */
    private void underlying(String[]... after) {
        market.bars(TradingFixtures.UNDERLYING_LISTING, StrategyFixtures.INTERVAL, TradingFixtures.candles(StrategyFixtures.START,
                StrategyFixtures.INTERVAL, TradingFixtures.concat(StrategyFixtures.bandReversion(), after)));
    }

    /** The product: flat at 2.00 up to the signal, then {@code after}. */
    private void product(String[]... after) {
        market.bars(TradingFixtures.PRODUCT_LISTING, StrategyFixtures.INTERVAL, TradingFixtures.candles(StrategyFixtures.START,
                StrategyFixtures.INTERVAL, TradingFixtures.concat(TradingFixtures.flat(ENTRY_BAR, "2"), after)));
    }

    private static String[] row(String open, String high, String low, String close) {
        return StrategyFixtures.row(open, high, low, close);
    }

    private StrategySpec rule(String id, Map<String, String> parameters) {
        StrategySpec base = strategies.defaults(id).orElseThrow();
        StrategySpec spec = new StrategySpec(base.strategyId(), base.ruleVersion(), base.parameters(), StrategyFixtures.INTERVAL, base.priceKind());
        for (Map.Entry<String, String> parameter : parameters.entrySet()) spec = spec.with(parameter.getKey(), new BigDecimal(parameter.getValue()));
        return spec;
    }

    private RunSpec spec(String variant, String capital, List<StrategySpec> exits) {
        return new RunSpec(RunSpec.Kind.REPLAY, RunSpec.ResearchQuestion.PRODUCT_CHOICE, variant, UNDERLYING,
                rule(StrategyIds.S3_BAND_REVERSION, Map.of()), exits, null, null, StrategyFixtures.START, null, Money.eur(capital), "",
                BigDecimal.ZERO, TradingFixtures.TARIFF_VERSION, "", RunSpec.SizeRule.FIXED_BUDGET);
    }

    private SimulatedTrade entered(RunSpec spec) {
        SimulationRun run = evaluation.start(spec);
        assertEquals(SimulationRun.State.FINISHED, run.state(), () -> evaluation.report(run.id()).findings().toString());
        List<SimulatedTrade> entered = new ArrayList<>();
        for (SimulatedTrade trade : evaluation.trades(run.id())) {
            if (trade.outcome() != SimulatedTrade.Outcome.NO_ENTRY) entered.add(trade);
        }
        assertEquals(1, entered.size(), () -> evaluation.trades(run.id()).toString());
        return entered.get(0);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    @Test void theSignalOfTheUnderlyingBuysTheProductAtTheProductsNextPriceAndFee() {
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.2", "98.9", "99"));
        product(row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.06", "2.04", "2.05"));

        SimulationRun run = evaluation.start(spec("product=" + PRODUCT, "1000", List.of()));
        SimulatedTrade trade = evaluation.trades(run.id()).stream().filter(found -> !found.entries().isEmpty()).findFirst().orElseThrow();

        VirtualFill buy = trade.entries().get(0);
        // Not the underlying's 98.90: the product's open of the bar after the confirmation.
        assertAmount("2.04", buy.price());
        assertEquals(StrategyFixtures.closeOf(ENTRY_BAR - 1), buy.time());
        // 1,000 EUR buy 488 pieces at 2.04 with the tariff's 3.90 EUR on top.
        assertAmount("488", buy.quantity());
        assertEquals(FeeStatus.ESTIMATED, buy.fee().status());
        assertTrue(Money.eur("3.90").sameValue(buy.fee().brokerFee().orElseThrow()));
        assertEquals(SimulatedTrade.Outcome.OPEN, trade.outcome());
        assertTrue(Finding.contains(evaluation.report(run.id()).findings(), SignalReplay.EXECUTION_IN_PRODUCT));
        // The moves after the entry are the product's, in percent of the product's entry price.
        assertEquals(new BigDecimal("-0.49"), trade.maxAdversePercent().orElseThrow());
    }

    @Test void theTargetOfTheUnderlyingSellsTheProductAtItsNextPriceNotAtTheLevel() {
        // The middle band at the signal is 99.795. Bar 23 of the underlying trades up to 100.
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "100", "98.9", "99.9"), row("99.9", "100", "99.8", "99.9"));
        product(row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.20", "2.05", "2.18"), row("2.15", "2.16", "2.14", "2.15"));

        SimulatedTrade trade = entered(spec("product=" + PRODUCT, "1000", List.of()));

        VirtualFill sale = trade.exits().get(0);
        assertEquals(OrderIntent.PROFIT_TARGET, sale.intent());
        assertEquals(VirtualFill.Certainty.FILLED, sale.certainty());
        // Known at the close of bar 23, sold at the open of the product's bar 24.
        assertAmount("2.15", sale.price());
        assertEquals(StrategyFixtures.closeOf(23), sale.time());
        assertTrue(Finding.contains(trade.findings(), SignalReplay.TARGET_IN_UNDERLYING));
        // 488 × (2.15 − 2.04) = 53.68, minus 3.90 for the purchase; the sale of 1,049.20 EUR is free.
        assertTrue(Money.eur("49.78").sameValue(trade.result().orElseThrow()));
    }

    @Test void withoutAProductPriceAfterTheSignalNothingIsBought() {
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.2", "98.9", "99"));
        product();

        SimulationRun run = evaluation.start(spec("product=" + PRODUCT, "1000", List.of()));

        List<SimulatedTrade> trades = evaluation.trades(run.id());
        assertTrue(trades.stream().allMatch(trade -> trade.outcome() == SimulatedTrade.Outcome.NO_ENTRY));
        assertTrue(trades.stream().anyMatch(trade -> Finding.contains(trade.findings(), ReplayMarket.NO_FOLLOWING_PRICE)));
    }

    @Test void theStopReadsTheProductsBarsAndTheProductsEntryPrice() {
        // The underlying never falls; the product loses more than 10 % of its entry price of 2.04.
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.2", "98.9", "99"), row("99", "99.2", "98.9", "99"));
        product(row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.05", "1.78", "1.80"), row("1.79", "1.80", "1.78", "1.79"));

        SimulatedTrade trade = entered(spec("product=" + PRODUCT, "1000", List.of(rule(StrategyIds.E4_PERCENT_STOP, Map.of("lossPercent", "10")))));

        VirtualFill sale = trade.exits().get(0);
        assertTrue(sale.intent().riskReducing());
        assertAmount("1.79", sale.price());
        assertEquals(SimulatedTrade.Outcome.LOSS, trade.outcome());
    }

    // ── E1 against the full sale ────────────────────────────────

    private void partialProfitPath() {
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.2", "98.9", "99"), row("99", "99.2", "98.9", "99"));
        // Entry at 2.00, low of the holding time 1.95, then a close at 2.12: six percent above the entry.
        product(row("2", "2.01", "1.95", "2"), row("2", "2.13", "2", "2.12"), row("2.12", "2.13", "2.11", "2.12"));
    }

    private StrategySpec partialProfit(String fraction) {
        return rule(StrategyIds.E1_PARTIAL_PROFIT, Map.of("targetPercent", "5", "fractionPercent", fraction));
    }

    @Test void e1SellsTheRulesShareWhenBothSalesReachTheTariffsVolume() {
        partialProfitPath();

        SimulatedTrade trade = entered(spec("product=" + PRODUCT, "5000", List.of(partialProfit("50"))));

        // 2,498 pieces; half at 2.12 is 2,647.88 EUR, the remainder at the low of 1.95 is 2,435.55 EUR: both above 1,000 EUR.
        assertAmount("2498", trade.entries().get(0).quantity());
        VirtualFill sale = trade.exits().get(0);
        assertEquals(OrderIntent.PARTIAL_PROFIT, sale.intent());
        assertAmount("1249", sale.quantity());
        assertTrue(Money.eur("0").sameValue(sale.fee().brokerFee().orElseThrow()));
        assertEquals(SimulatedTrade.Outcome.OPEN, trade.outcome());
    }

    @Test void e1RaisesAShareThatMissesTheVolumeToTheSmallestSaleThatReachesIt() {
        partialProfitPath();

        SimulatedTrade trade = entered(spec("product=" + PRODUCT, "3000", List.of(partialProfit("25"))));

        // 1,498 pieces; a quarter is 374 pieces or 792.88 EUR. 472 pieces reach 1,000.64 EUR, and 1,026 remain.
        assertAmount("1498", trade.entries().get(0).quantity());
        assertAmount("472", trade.exits().get(0).quantity());
        assertTrue(Finding.contains(trade.findings(), ReplayMarket.SPLIT_ADJUSTED));
    }

    @Test void e1SellsNothingWhenNoSplitKeepsBothSalesAboveTheVolume() {
        partialProfitPath();

        SimulatedTrade trade = entered(spec("product=" + PRODUCT, "1500", List.of(partialProfit("50"))));

        // 748 pieces: 472 for the first sale and 513 for the remainder at 1.95 would be needed.
        assertAmount("748", trade.entries().get(0).quantity());
        assertTrue(trade.exits().isEmpty());
        assertTrue(Finding.contains(trade.findings(), Finding.Codes.SPLIT_IMPOSSIBLE));
        assertEquals(SimulatedTrade.Outcome.OPEN, trade.outcome());
    }

    @Test void theFullSaleVariantSellsEverythingOnTheSameSignal() {
        partialProfitPath();

        SimulatedTrade split = entered(spec("product=" + PRODUCT, "1500", List.of(partialProfit("50"))));
        SimulatedTrade full = entered(spec("product=" + PRODUCT + ";partial=full", "1500", List.of(partialProfit("50"))));

        assertTrue(split.result().isEmpty());
        assertAmount("748", full.exits().get(0).quantity());
        assertTrue(Finding.contains(full.findings(), SignalReplay.FULL_INSTEAD_OF_PARTIAL));
        // 748 × (2.12 − 2.00) = 89.76 minus 3.90 for the purchase; the sale of 1,585.76 EUR is free.
        assertTrue(Money.eur("85.86").sameValue(full.result().orElseThrow()));
        assertFalse(Finding.contains(full.findings(), Finding.Codes.SPLIT_IMPOSSIBLE));
    }

    @Test void aShadowRunInTheProductIsValuedAtTheProductsBid() {
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.2", "98.9", "99"));
        product(row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.06", "2.04", "2.05"));
        RunSpec replay = spec("product=" + PRODUCT, "1000", List.of());
        evaluation.start(new RunSpec(RunSpec.Kind.LIVE_SHADOW, null, replay.variant(), UNDERLYING, replay.entry(), List.of(), null, null,
                StrategyFixtures.START, null, replay.initialCapital(), "", BigDecimal.ZERO, "", "", RunSpec.SizeRule.FIXED_BUDGET));
        market.quote(TradingFixtures.quote(TradingFixtures.PRODUCT_LISTING, "2.10", "2.12"));
        market.quote(TradingFixtures.quote(TradingFixtures.UNDERLYING_LISTING, "99", "99.1"));

        ShadowPosition position = evaluation.shadowPortfolio().stream().filter(found -> found.quantity().signum() > 0).findFirst().orElseThrow();

        assertEquals(TradingFixtures.PRODUCT.instrumentId(), position.product().instrumentId());
        assertTrue(Money.eur("1024.80").sameValue(position.valueAtBid().orElseThrow()));
        assertEquals(OrderDraft.Side.BUY, position.fills().get(0).side());
    }
}
