package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.strategy.StrategyModule;
import com.aresstack.aitrader.application.currency.CurrencyRates;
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
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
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
    private CurrencyRates rates = CurrencyRates.none();
    private final TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO,
            Clock.fixed(StrategyFixtures.START.plus(Duration.ofDays(2)), TradingFixtures.ZONE));
    private final CostPlanning costs = CostModule.create(environment, TradingFixtures::tariff);
    private final StrategyAnalysis strategies = StrategyModule.create(environment, new Ta4jIndicatorEngine());
    private Evaluation evaluation;

    @BeforeEach void wire() {
        market.sheet(sheet("Discount Call", "19.06.2026"));
        evaluation = evaluation(environment);
    }

    private static ProductSheet sheet(String type, String valuation) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Typ", type.contains("@") ? type.substring(0, type.indexOf('@')) : type);
        fields.put("Basiswert", TradingFixtures.UNDERLYING.name());
        fields.put("Basispreis", "90,00 EUR");
        if (type.startsWith("Discount")) fields.put("Cap", "110,00 EUR");
        else fields.put("Knock-Out-Barriere", type.substring(type.indexOf('@') + 1) + " EUR");
        fields.put("Bezugsverhältnis", "0,1");
        fields.put("Bewertungstag", valuation);
        fields.put("Währung", "EUR");
        fields.put("Emittent", TradingFixtures.ISSUER);
        return new ProductSheet(TradingFixtures.PRODUCT, fields, TradingFixtures.SOURCE, "", TradingFixtures.NOW);
    }

    private Evaluation evaluation(TradingEnvironment at) {
        return new ReplayEvaluation(at, RunStore.inMemory(), market, costs, DerivativeModule.create(at, costs),
                strategies, TradePlans.unavailable("test"), TradeHistory.unavailable("test"), rates);
    }

    /** The data supply confirms the demo share as the product's underlying and has its daily closes from 2 March on. */
    private void linkedWithDailyCloses(String... closes) {
        market.link(UnderlyingLink.unique(TradingFixtures.PRODUCT, new UnderlyingId("WKN:" + TradingFixtures.UNDERLYING.wkn()),
                TradingFixtures.UNDERLYING, TradingFixtures.SOURCE));
        String[][] rows = new String[closes.length][];
        for (int i = 0; i < closes.length; i++) rows[i] = row(closes[i], closes[i], closes[i], closes[i]);
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY,
                TradingFixtures.candles(Instant.parse("2026-03-02T00:00:00Z"), AggregationPeriod.ONE_DAY, rows));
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

    // ── The product ends during the run ─────────────────────

    private TradingEnvironment twoWeeksLater() {
        return TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(StrategyFixtures.START.plus(Duration.ofDays(14)), TradingFixtures.ZONE));
    }

    @Test void aProductHeldPastItsValuationDayIsPaidOutByItsTermsAndTheLaterClosesAreNamed() {
        market.sheet(sheet("Discount Call", "03.03.2026"));
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.2", "98.9", "99"));
        product(row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.06", "2.04", "2.05"));
        // 2 March 99, valuation day 3 March 99, then 4 March 101 and 5 March 106.
        linkedWithDailyCloses("99", "99", "101", "106");
        evaluation = evaluation(twoWeeksLater());

        SimulatedTrade trade = entered(spec("product=" + PRODUCT, "1000", List.of()));

        VirtualFill payout = trade.exits().get(0);
        assertEquals(OrderIntent.PRODUCT_TERMINATION, payout.intent());
        // (99 − 90) × 0.1 = 0.90 per piece, without a sale fee.
        assertAmount("0.9", payout.price());
        assertTrue(Money.eur("0").sameValue(payout.fee().brokerFee().orElseThrow()));
        // 488 pieces bought at 2.04 for 995.52 EUR plus 3.90 EUR; paid 439.20 EUR.
        assertEquals(SimulatedTrade.Outcome.LOSS, trade.outcome());
        assertTrue(Money.eur("-560.22").sameValue(trade.result().orElseThrow()));
        Finding term = trade.findings().stream().filter(finding -> finding.code().equals(ProductLife.TERM_AT_ENTRY)).findFirst().orElseThrow();
        assertTrue(term.message().contains("1 Tage"), term::message);
        Finding ranOut = trade.findings().stream().filter(finding -> finding.code().equals(ProductLife.TIME_RAN_OUT)).findFirst().orElseThrow();
        // Two days after the valuation day the underlying closed at 106, which would have paid 1.60.
        assertTrue(ranOut.message().contains("106") && ranOut.message().contains("1.6"), ranOut::message);
        // The report says in one line how the run's positions ended with their product.
        SimulationRun run = evaluation.runs().get(0);
        Finding summary = evaluation.report(run.id()).findings().stream().filter(finding -> finding.code().equals(ProductLife.MATURITY_SUMMARY))
                .findFirst().orElseThrow();
        assertTrue(summary.message().startsWith("1 Positionen") && summary.message().contains("-560.22") && summary.message().contains("Bei 1 davon"),
                summary::message);
    }

    @Test void withoutTheUnderlyingsCloseOnTheValuationDayTheEndedProductIsNeitherWonNorLost() {
        market.sheet(sheet("Discount Call", "03.03.2026"));
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.2", "98.9", "99"));
        product(row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.06", "2.04", "2.05"));
        linkedWithDailyCloses("99");
        evaluation = evaluation(twoWeeksLater());

        SimulatedTrade trade = entered(spec("product=" + PRODUCT, "1000", List.of()));

        assertEquals(SimulatedTrade.Outcome.INDETERMINATE, trade.outcome());
        assertTrue(trade.result().isEmpty());
        assertTrue(Finding.contains(trade.findings(), ProductLife.ENDED_UNVALUED));
    }

    @Test void aSignalOnOrAfterTheValuationDayBuysNothing() {
        market.sheet(sheet("Discount Call", "02.03.2026"));
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.2", "98.9", "99"));
        product(row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.06", "2.04", "2.05"));

        SimulationRun run = evaluation.start(spec("product=" + PRODUCT, "1000", List.of()));

        List<SimulatedTrade> trades = evaluation.trades(run.id());
        assertTrue(trades.stream().allMatch(trade -> trade.outcome() == SimulatedTrade.Outcome.NO_ENTRY));
        assertTrue(trades.stream().anyMatch(trade -> Finding.contains(trade.findings(), ProductLife.PRODUCT_EXPIRED)));
    }

    @Test void aProductKnockedOutBeforeTheSignalIsNotBoughtAnyMore() {
        // The dip that sets up the signal trades down to 96.80, through a barrier of 97.50.
        market.sheet(sheet("Turbo Long@97,50", "19.06.2026"));
        linkedWithDailyCloses("99");
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.2", "98.9", "99"));
        product(row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.06", "2.04", "2.05"));

        SimulationRun run = evaluation.start(spec("product=" + PRODUCT, "1000", List.of()));

        List<SimulatedTrade> trades = evaluation.trades(run.id());
        assertTrue(trades.stream().allMatch(trade -> trade.outcome() == SimulatedTrade.Outcome.NO_ENTRY));
        assertTrue(trades.stream().anyMatch(trade -> Finding.contains(trade.findings(), ProductLife.KNOCKED_OUT)));
        assertTrue(Finding.contains(evaluation.report(run.id()).findings(), ProductLife.KNOCKED_OUT));
    }

    @Test void aKnockOutProductEndsInTheBarThatTouchesItsBarrier() {
        market.sheet(sheet("Turbo Long@96,50", "19.06.2026"));
        linkedWithDailyCloses("99");
        // After the entry the underlying trades down to 96.40, below the barrier of 96.50, and recovers.
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.1", "96.4", "98.5"), row("98.5", "101", "98.5", "100.5"));
        product(row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.06", "0.01", "0.01"), row("0.01", "0.01", "0.01", "0.01"));

        SimulatedTrade trade = entered(spec("product=" + PRODUCT, "1000", List.of()));

        VirtualFill end = trade.exits().get(0);
        assertEquals(OrderIntent.PRODUCT_TERMINATION, end.intent());
        assertTrue(Finding.contains(end.findings(), ProductLife.KNOCKED_OUT));
        assertAmount("0", end.price());
        assertEquals(StrategyFixtures.closeOf(ENTRY_BAR), end.time());
        // All pieces are gone at nothing; the recovery afterwards counts for nothing. (The demo tariff knows no
        // fee for this product group, so the trade carries no net result.)
        assertAmount(trade.entries().get(0).quantity().toPlainString(), end.quantity());
        assertEquals(1, trade.exits().size());
    }

    @Test void aPositionBoughtInsideTheKnockOutBarEndsWithoutAClaimedResult() {
        market.sheet(sheet("Turbo Long@96,50", "19.06.2026"));
        linkedWithDailyCloses("99");
        // The bar of the underlying in which the order fills also trades down to 96.40, below the barrier of 96.50.
        underlying(row("98.9", "99.2", "96.4", "99"), row("99", "101", "98.9", "100.5"), row("100.5", "101", "100", "100.5"));
        // The product's bars begin five minutes inside the underlying's, so the purchase lies within that bar.
        market.bars(TradingFixtures.PRODUCT_LISTING, StrategyFixtures.INTERVAL, TradingFixtures.candles(StrategyFixtures.START.plus(Duration.ofMinutes(5)),
                StrategyFixtures.INTERVAL, TradingFixtures.concat(TradingFixtures.flat(ENTRY_BAR, "2"),
                        new String[][] {row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.30", "2.04", "2.30"), row("2.30", "2.30", "2.30", "2.30")})));

        SimulationRun run = evaluation.start(spec("product=" + PRODUCT, "1000", List.of(rule(StrategyIds.E4_PERCENT_STOP, Map.of("lossPercent", "10")))));

        List<SimulatedTrade> entered = evaluation.trades(run.id()).stream().filter(trade -> !trade.entries().isEmpty()).toList();
        assertEquals(1, entered.size(), entered::toString);
        SimulatedTrade trade = entered.get(0);
        assertEquals(StrategyFixtures.START.plus(Duration.ofMinutes(15L * ENTRY_BAR + 5)), trade.entries().get(0).time());
        // Neither kept open nor sold later at the product's prices: the outcome is not known.
        assertEquals(SimulatedTrade.Outcome.INDETERMINATE, trade.outcome());
        assertTrue(trade.result().isEmpty());
        assertEquals(1, trade.exits().size());
        assertEquals(VirtualFill.Certainty.INDETERMINATE, trade.exits().get(0).certainty());
        assertTrue(Finding.contains(trade.findings(), SignalReplay.ENTRY_IN_KNOCK_OUT_BAR));
        assertTrue(Finding.contains(evaluation.report(run.id()).findings(), ProductLife.KNOCKED_OUT));
    }

    @Test void anEndedProductWithoutAKnownPayoutIsNoHoldingOfTheShadowPortfolio() {
        market.sheet(sheet("Discount Call", "03.03.2026"));
        underlying(row("98.9", "99.2", "98.8", "99"), row("99", "99.2", "98.9", "99"));
        product(row("2.04", "2.06", "2.03", "2.05"), row("2.05", "2.06", "2.04", "2.05"));
        linkedWithDailyCloses("99");
        evaluation = evaluation(twoWeeksLater());
        RunSpec replay = spec("product=" + PRODUCT, "1000", List.of());
        evaluation.start(new RunSpec(RunSpec.Kind.LIVE_SHADOW, null, replay.variant(), UNDERLYING, replay.entry(), List.of(), null, null,
                StrategyFixtures.START, null, replay.initialCapital(), "", BigDecimal.ZERO, "", "", RunSpec.SizeRule.FIXED_BUDGET));
        market.quote(TradingFixtures.quote(TradingFixtures.PRODUCT_LISTING, "2.10", "2.12"));

        ShadowPosition position = evaluation.shadowPortfolio().stream().filter(found -> !found.fills().isEmpty()).findFirst().orElseThrow();

        // Nothing left to sell or to value, no result claimed, and the 999.42 EUR it cost stay bound.
        assertAmount("0", position.quantity());
        assertTrue(position.valueAtBid().isEmpty());
        assertTrue(position.realised().isEmpty());
        assertTrue(Money.eur("999.42").sameValue(position.cost()));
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
