package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.history.HistoryFixtures;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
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
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The reference position of {@link HistoryVariantsTest} with the cost planning and the derivative
 * valuation themselves instead of stand-ins: fees come from the synthetic demo tariff, the payout
 * from the product's terms.
 */
class HistoryWithCostsAndTermsTest {
    private static final LocalDate VALUATION = LocalDate.of(2026, 2, 13);

    private final TestMarket market = new TestMarket();
    private final TradeHistoryStore trades = TradeHistoryStore.inMemory();
    private final TradeHistory history = new ImportedHistory(List.of(), trades);
    private Evaluation evaluation;

    @BeforeEach void importThePosition() {
        ImportSource source = HistoryFixtures.source(ImportSource.Kind.TURNOVER_OVERVIEW, "demo-file-1");
        List<ImportedTrade> rows = new ArrayList<>(HistoryFixtures.referenceTrades());
        rows.add(HistoryFixtures.trade(source, 4, TradingFixtures.PRODUCT, OrderDraft.Side.SELL, "30", "5", HistoryFixtures.SALE.plusDays(7)));
        trades.append(rows);
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
        CostPlanning costs = CostModule.create(environment, TradingFixtures::tariff);
        evaluation = new ReplayEvaluation(environment, RunStore.inMemory(), market, costs, DerivativeModule.create(environment, costs),
                new TestStrategies(), TradePlans.unavailable("test"), history);
    }

    /** A discount call in EUR: strike 90, cap 110, one tenth of a share, valued on {@link #VALUATION}. */
    private static ProductSheet sheet() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Typ", "Discount Call");
        fields.put("Basiswert", TradingFixtures.UNDERLYING.name());
        fields.put("Basispreis", "90,00 EUR");
        fields.put("Cap", "110,00 EUR");
        fields.put("Bezugsverhältnis", "0,1");
        fields.put("Bewertungstag", "13.02.2026");
        fields.put("Fälligkeit", "20.02.2026");
        fields.put("Währung", "EUR");
        fields.put("Quanto", "Nein");
        fields.put("Emittent", TradingFixtures.ISSUER);
        return new ProductSheet(TradingFixtures.PRODUCT, fields, TradingFixtures.SOURCE, "", TradingFixtures.NOW);
    }

    private static RunSpec spec(String variant) {
        return new RunSpec(RunSpec.Kind.REPLAY, RunSpec.ResearchQuestion.EXIT, variant, "", null, List.of(), null, null, null, null,
                null, "", BigDecimal.ZERO, "", "", RunSpec.SizeRule.AS_TRADED);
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

    private void laterPrices() {
        market.bars(TradingFixtures.PRODUCT_LISTING, AggregationPeriod.ONE_DAY, List.of(
                day(HistoryFixtures.FIRST_BUY, "2", "2.2", "1.9", "2.1"),
                day(HistoryFixtures.SALE.plusDays(1), "4.5", "4.6", "4.4", "4.5"),
                day(HistoryFixtures.SALE.plusDays(8), "5.5", "5.6", "5.4", "5.5")));
    }

    @Test void heldToTheValuationDayThePositionIsPaidOutByItsTerms() {
        market.sheet(sheet()).link(UnderlyingLink.unique(TradingFixtures.PRODUCT, new UnderlyingId("WKN:" + TradingFixtures.UNDERLYING.wkn()),
                TradingFixtures.UNDERLYING, TradingFixtures.SOURCE));
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, List.of(
                day(VALUATION.minusDays(1), "118", "121", "117", "120"),
                day(VALUATION, "104", "106", "103", "105")));

        SimulatedTrade trade = only(spec("maturity"));

        VirtualFill payout = trade.exits().get(0);
        assertEquals(OrderIntent.PRODUCT_TERMINATION, payout.intent());
        // (105 − 90) × 0.1 = 1.50 per piece; the day before would have paid the cap.
        assertEquals(0, new BigDecimal("1.5").compareTo(payout.price()));
        assertTrue(payout.findings().stream().map(Finding::code).anyMatch("PAYOUT_BY_TERMS"::equals));
        // 150 pieces paid 225 EUR without a sale fee, against 350 EUR cost.
        assertEquals(SimulatedTrade.Outcome.LOSS, trade.outcome());
        assertTrue(Money.eur("-125").sameValue(trade.result().orElseThrow()));
    }

    @Test void withoutTheUnderlyingsCloseOnTheValuationDayNothingIsPaid() {
        market.sheet(sheet()).link(UnderlyingLink.unique(TradingFixtures.PRODUCT, new UnderlyingId("WKN:" + TradingFixtures.UNDERLYING.wkn()),
                TradingFixtures.UNDERLYING, TradingFixtures.SOURCE));
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, List.of(day(VALUATION.minusDays(1), "118", "121", "117", "120")));

        SimulatedTrade trade = only(spec("maturity"));

        assertEquals(SimulatedTrade.Outcome.INDETERMINATE, trade.outcome());
        assertTrue(trade.result().isEmpty());
    }

    @Test void laterSalesCostWhatTheTariffSaysForThisProduct() {
        market.sheet(sheet());
        laterPrices();

        SimulatedTrade trade = only(spec("sell+1d"));

        // 120 at 4.50 = 540 EUR and 30 at 5.50 = 165 EUR are both below the 1,000 EUR threshold: 3.90 EUR each.
        for (VirtualFill sale : trade.exits()) {
            assertEquals(FeeStatus.ESTIMATED, sale.fee().status());
            assertTrue(Money.eur("3.90").sameValue(sale.fee().brokerFee().orElseThrow()));
        }
        assertTrue(Money.eur("347.20").sameValue(trade.result().orElseThrow()));
    }

    @Test void withoutKnownIssuerTheFeeStaysUnknownAndSoDoesTheResult() {
        laterPrices();

        SimulatedTrade trade = only(spec("sell+1d"));

        assertEquals(FeeStatus.UNKNOWN, trade.exits().get(0).fee().status());
        assertTrue(trade.result().isEmpty());
    }
}
