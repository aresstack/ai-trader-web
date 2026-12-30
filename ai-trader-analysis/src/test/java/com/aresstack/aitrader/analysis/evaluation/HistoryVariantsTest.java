package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.history.HistoryFixtures;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.RunStore;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.history.TradeHistoryStore;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The real reference position under other sizes and exits: buy 100 at 2, buy 50 at 3, sell 120 at
 * 4 and the remaining 30 at 5. As traded it cost 350 EUR and made 280 EUR.
 */
class HistoryVariantsTest {
    private final TestMarket market = new TestMarket();
    private final TradeHistoryStore trades = TradeHistoryStore.inMemory();
    private final TradeHistory history = new ImportedHistory(List.of(), trades, CurrencyRates.none());
    private Evaluation evaluation;

    @BeforeEach void importThePosition() {
        ImportSource source = HistoryFixtures.source(ImportSource.Kind.TURNOVER_OVERVIEW, "demo-file-1");
        List<ImportedTrade> rows = new ArrayList<>(HistoryFixtures.referenceTrades());
        rows.add(HistoryFixtures.trade(source, 4, TradingFixtures.PRODUCT, OrderDraft.Side.SELL, "30", "5", HistoryFixtures.SALE.plusDays(7)));
        trades.append(rows);
        evaluation = new ReplayEvaluation(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()), RunStore.inMemory(), market,
                TestMarket.flatFee("1"), DerivativeAnalysis.unavailable("test"), new TestStrategies(), TradePlans.unavailable("test"), history,
                CurrencyRates.none());
    }

    private static RunSpec spec(String variant, RunSpec.SizeRule rule, String capital, List<StrategySpec> exits) {
        return new RunSpec(RunSpec.Kind.REPLAY, RunSpec.ResearchQuestion.EXIT, variant, "", null, exits, null, null, null, null,
                capital == null ? null : Money.eur(capital), "", BigDecimal.ZERO, "", "", rule);
    }

    private SimulatedTrade only(RunSpec spec) {
        SimulationRun run = evaluation.start(spec);
        assertEquals(SimulationRun.State.FINISHED, run.state());
        List<SimulatedTrade> result = evaluation.trades(run.id());
        assertEquals(1, result.size());
        return result.get(0);
    }

    private static Candle day(LocalDate day, String open, String high, String low, String close) {
        Instant time = day.atTime(9, 0).atZone(TradingFixtures.ZONE).toInstant();
        return new Candle(time, new BigDecimal(open), new BigDecimal(high), new BigDecimal(low), new BigDecimal(close), 1000L);
    }

    @Test void theOriginalVariantReproducesTheRealResultFromTheBookedAmounts() {
        SimulatedTrade trade = only(spec("original", RunSpec.SizeRule.AS_TRADED, null, List.of()));
        assertEquals(SimulatedTrade.Outcome.WIN, trade.outcome());
        assertTrue(Money.eur("280").sameValue(trade.result().orElseThrow()));
        assertEquals(2, trade.entries().size());
        assertEquals(2, trade.exits().size());
        assertTrue(trade.exits().stream().allMatch(fill -> fill.certainty() == VirtualFill.Certainty.FILLED));
        assertTrue(Finding.contains(trade.findings(), HistoryVariants.COSTS_NOT_STATED));
        // No bars of the product: the moves after the entry are not covered.
        assertTrue(Finding.contains(trade.findings(), ReplayMarket.COVERAGE_MISSING));
        assertEquals(Optional.empty(), trade.maxAdversePercent());
    }

    @Test void withOnlyTheFirstOrderBothSaleAssumptionsAreShown() {
        SimulatedTrade trade = only(spec("original", RunSpec.SizeRule.FIRST_ORDER_ONLY, null, List.of()));
        assertEquals(1, trade.entries().size());
        // In order: the first sale takes all 100 pieces at 4. In proportion: 80 at 4 and 20 at 5.
        assertTrue(Money.eur("200").sameValue(trade.result().orElseThrow()));
        assertTrue(Money.eur("200").sameValue(trade.conservative().orElseThrow()));
        assertTrue(Money.eur("220").sameValue(trade.favourable().orElseThrow()));
        assertTrue(Finding.contains(trade.findings(), HistoryVariants.SIZE_ASSUMPTIONS));
    }

    @Test void aFixedBudgetCutsTheLaterPurchaseToWholePieces() {
        SimulatedTrade trade = only(spec("original", RunSpec.SizeRule.FIXED_BUDGET, "250", List.of()));
        assertEquals(0, new BigDecimal("16").compareTo(trade.entries().get(1).quantity()));
        // 116 pieces for 248 EUR, all sold with the first sale at 4.
        assertTrue(Money.eur("216").sameValue(trade.result().orElseThrow()));
    }

    @Test void sellingEverythingAtTheFirstSaleInsteadOfAPart() {
        SimulatedTrade trade = only(spec("full-sale", RunSpec.SizeRule.AS_TRADED, null, List.of()));
        assertEquals(1, trade.exits().size());
        assertTrue(Money.eur("250").sameValue(trade.result().orElseThrow()));
    }

    @Test void laterSalesTakeTheProductsPriceOfThatDayAndTheTariffsFee() {
        market.bars(TradingFixtures.PRODUCT_LISTING, AggregationPeriod.ONE_DAY, List.of(
                day(HistoryFixtures.FIRST_BUY, "2", "2.2", "1.9", "2.1"),
                day(HistoryFixtures.FIRST_BUY.plusDays(1), "2.1", "3.2", "1.8", "3"),
                day(HistoryFixtures.SALE.plusDays(1), "4.5", "4.6", "4.4", "4.5"),
                day(HistoryFixtures.SALE.plusDays(8), "5.5", "5.6", "5.4", "5.5")));

        SimulatedTrade trade = only(spec("sell+1d", RunSpec.SizeRule.AS_TRADED, null, List.of()));

        assertEquals(SimulatedTrade.Outcome.WIN, trade.outcome());
        // 120 at 4.50 and 30 at 5.50, 1 EUR fee each, against 350 EUR cost.
        assertTrue(Money.eur("353").sameValue(trade.result().orElseThrow()));
        // Average entry 2.3333; the entry day's own bar is left out. Lowest low after it 1.80, highest high 5.60.
        assertEquals(new BigDecimal("-22.86"), trade.maxAdversePercent().orElseThrow());
        assertEquals(new BigDecimal("140.00"), trade.maxFavourablePercent().orElseThrow());
    }

    @Test void withoutATradablePriceOnTheLaterDayTheSaleStaysIndeterminate() {
        market.bars(TradingFixtures.PRODUCT_LISTING, AggregationPeriod.ONE_DAY, List.of(day(HistoryFixtures.SALE.plusDays(1), "4.5", "4.6", "4.4", "4.5")));

        SimulationRun run = evaluation.start(spec("sell+3d", RunSpec.SizeRule.AS_TRADED, null, List.of()));
        SimulatedTrade trade = evaluation.trades(run.id()).get(0);

        assertEquals(SimulatedTrade.Outcome.INDETERMINATE, trade.outcome());
        assertEquals(Optional.empty(), trade.result());
        assertTrue(trade.exits().stream().allMatch(fill -> fill.certainty() == VirtualFill.Certainty.INDETERMINATE && fill.price() == null));
        assertTrue(Finding.contains(evaluation.report(run.id()).findings(), Finding.Codes.FILL_INDETERMINATE));
    }

    @Test void holdingToMaturityNeedsVerifiedTermsAndNeverUsesAnIntrinsicValue() {
        SimulatedTrade trade = only(spec("maturity", RunSpec.SizeRule.AS_TRADED, null, List.of()));
        assertEquals(SimulatedTrade.Outcome.INDETERMINATE, trade.outcome());
        assertEquals(null, trade.exits().get(0).price());
    }

    @Test void anExitStrategySellsTheRealEntryOnItsFirstSignal() {
        market.bars(TradingFixtures.PRODUCT_LISTING, AggregationPeriod.ONE_DAY, List.of(
                day(HistoryFixtures.FIRST_BUY.minusDays(1), "2", "2", "2", "2"),
                day(HistoryFixtures.FIRST_BUY, "2", "2.2", "1.9", "2.1"),
                day(HistoryFixtures.FIRST_BUY.plusDays(1), "2.1", "2.2", "1.4", "1.5"),
                day(HistoryFixtures.FIRST_BUY.plusDays(2), "1.6", "1.7", "1.5", "1.6")));
        StrategySpec stop = TestStrategies.spec(TestStrategies.STOP, Map.of("below", "1.8"));

        SimulatedTrade trade = only(spec("stop", RunSpec.SizeRule.AS_TRADED, null, List.of(stop)));

        // The close of 1.50 confirms the stop; all 150 pieces go at the next open of 1.60.
        assertEquals(1, trade.exits().size());
        assertEquals(0, new BigDecimal("1.6").compareTo(trade.exits().get(0).price()));
        assertEquals(0, new BigDecimal("150").compareTo(trade.exits().get(0).quantity()));
        assertTrue(Money.eur("-111").sameValue(trade.result().orElseThrow()));
        assertEquals(SimulatedTrade.Outcome.LOSS, trade.outcome());
    }

    @Test void simulatedAndRealFiguresStayInSeparateReports() {
        SimulationRun run = evaluation.start(spec("full-sale", RunSpec.SizeRule.AS_TRADED, null, List.of()));
        PerformanceReport simulated = evaluation.report(run.id());
        PerformanceReport real = history.report();
        assertEquals(PerformanceReport.Origin.SIMULATED, simulated.origin());
        assertEquals(PerformanceReport.Origin.REAL, real.origin());
        assertTrue(Money.eur("250").sameValue(simulated.netProfit()));
        assertTrue(Money.eur("280").sameValue(real.netProfit()));
        assertEquals(List.of(simulated), evaluation.compare(List.of(run.id())));
    }

    @Test void anUnknownVariantDecidesNothing() {
        SimulatedTrade trade = only(spec("irgendwas", RunSpec.SizeRule.AS_TRADED, null, List.of()));
        assertEquals(SimulatedTrade.Outcome.INDETERMINATE, trade.outcome());
        assertTrue(Finding.contains(trade.findings(), HistoryVariants.VARIANT_UNKNOWN));
    }
}
