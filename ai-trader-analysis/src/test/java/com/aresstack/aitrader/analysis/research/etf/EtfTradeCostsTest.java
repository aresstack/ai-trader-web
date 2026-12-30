package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.analysis.TestRates;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Function;

import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

/** T11: the worked example with its synthetic tariff, a sale fee that varies with the volume, and a change of tick size. */
class EtfTradeCostsTest {
    private static final List<BigDecimal> TARGETS = List.of(new BigDecimal("10"), new BigDecimal("50"));

    private static EtfCostComparison compare(Function<FeeRequest, FeeQuote> fee, PriceGrid grid, List<BigDecimal> targets) {
        return new EtfTradeCosts(costs(fee), List::of).compare(new EtfTradeCosts.Request(
                product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), TRADEGATE, new BigDecimal("100.00"), new BigDecimal("99.90"),
                Money.eur("2000"), targets, grid, "comdirect", "", NOW, null, null, null));
    }

    private static void assertPrice(String expected, java.util.Optional<BigDecimal> actual) {
        assertTrue(actual.isPresent(), "price expected");
        assertEquals(0, new BigDecimal(expected).compareTo(actual.get()), "expected " + expected + " but was " + actual.get());
    }

    /** Purchase free, sale 12.40 EUR whatever the volume. */
    private static FeeQuote sample(FeeRequest request) {
        return request.side() == OrderDraft.Side.BUY ? flat("0") : flat("12.40");
    }

    @Test void theWorkedExampleGivesItsFourResults() {
        EtfCostComparison comparison = compare(EtfTradeCostsTest::sample, PriceGrid.uniform("0.01"), TARGETS);

        assertEquals(0, new BigDecimal("20").compareTo(comparison.quantity()));
        assertTrue(Money.eur("2000").sameValue(comparison.purchaseVolume()));
        assertTrue(Money.eur("0").sameValue(comparison.remainingBudget().orElseThrow()));
        assertTrue(Money.eur("-14.40").sameValue(comparison.immediateExit().orElseThrow()), "20 × (99.90 − 100.00) − 0 − 12.40");
        assertPrice("100.62", comparison.breakEven().bid());
        assertPrice("101.12", comparison.target("10").orElseThrow().bid());
        assertPrice("103.12", comparison.target("50").orElseThrow().bid());
        assertTrue(Money.eur("0").sameValue(comparison.breakEven().result().orElseThrow()));
        assertEquals(new BigDecimal("0.72"), comparison.breakEven().moveFromBid().orElseThrow(), "from the bid of 99.90");
        assertTrue(comparison.gridVerified());
        assertEquals(0, new BigDecimal("0.10").compareTo(comparison.spread().orElseThrow()));
    }

    @Test void theSpreadIsNotDeductedTwice() {
        EtfCostComparison comparison = compare(request -> flat("0"), PriceGrid.uniform("0.01"), List.of());
        assertTrue(Money.eur("-2.00").sameValue(comparison.immediateExit().orElseThrow()), "only 20 × the spread of 0.10");
        assertPrice("100.00", comparison.breakEven().bid());
    }

    @Test void aPercentageSaleFeeIsDeterminedAnewAtTheTargetPrice() {
        // 1 % of the sale volume: 20p × 0.99 − 2000 ≥ 10 needs p ≥ 101.5152.
        EtfCostComparison comparison = compare(request -> request.side() == OrderDraft.Side.BUY ? flat("0")
                : fee(request.volume().amount().multiply(new BigDecimal("0.01"))), PriceGrid.uniform("0.01"), List.of(new BigDecimal("10")));
        EtfCostComparison.PriceTarget target = comparison.target("10").orElseThrow();
        assertPrice("101.52", target.bid());
        assertTrue(Money.eur("20.304").sameValue(target.fee().total().orElseThrow()), "fee at the target price, not at today's bid");
        assertTrue(Money.eur("10.096").sameValue(target.result().orElseThrow()));
        assertPrice("101.02", comparison.breakEven().bid());
    }

    @Test void aFeeThatJumpsAtAVolumeThresholdIsSearchedAcrossBothRanges() {
        // Sale costs 5 EUR below 2,010 EUR volume and 30 EUR from there, i.e. from a bid of 100.50.
        Function<FeeRequest, FeeQuote> stepped = request -> request.side() == OrderDraft.Side.BUY ? flat("0")
                : request.volume().amount().compareTo(new BigDecimal("2010")) < 0 ? flat("5") : flat("30");
        EtfCostComparison comparison = compare(stepped, PriceGrid.uniform("0.01"), List.of(new BigDecimal("4.90"), new BigDecimal("10")));

        assertPrice("100.25", comparison.breakEven().bid());
        // 4.90 EUR is missed by ten cents at 100.49 in the cheap range; above the threshold it needs 101.75.
        assertPrice("101.75", comparison.target("4.90").orElseThrow().bid());
        assertTrue(Money.eur("30").sameValue(comparison.target("4.90").orElseThrow().fee().total().orElseThrow()));
        assertPrice("102.00", comparison.target("10").orElseThrow().bid());
    }

    @Test void aChangeOfTickSizeMovesTheTargetToTheNextValidPrice() {
        PriceGrid grid = new PriceGrid(List.of(new PriceGrid.Step(BigDecimal.ZERO, new BigDecimal("0.01")),
                new PriceGrid.Step(new BigDecimal("101"), new BigDecimal("0.05"))));
        EtfCostComparison comparison = compare(EtfTradeCostsTest::sample, grid, TARGETS);
        assertPrice("100.62", comparison.breakEven().bid());
        assertPrice("101.15", comparison.target("10").orElseThrow().bid());
        assertPrice("103.15", comparison.target("50").orElseThrow().bid());
        assertTrue(Money.eur("10.60").sameValue(comparison.target("10").orElseThrow().result().orElseThrow()));
    }

    @Test void withoutAKnownGridTheTargetsAreMarkedAsUnverified() {
        EtfCostComparison comparison = compare(EtfTradeCostsTest::sample, PriceGrid.unknown(), TARGETS);
        assertPrice("100.62", comparison.breakEven().bid());
        assertFalse(comparison.gridVerified());
        assertTrue(Finding.contains(comparison.findings(), Finding.Codes.PRICE_GRID_UNKNOWN));
    }

    @Test void purchaseCostsReduceTheQuantityAndAreCoveredByTheTargets() {
        EtfCostComparison comparison = compare(request -> flat("12.40"), PriceGrid.uniform("0.01"), List.of(new BigDecimal("10")));
        assertEquals(0, new BigDecimal("19").compareTo(comparison.quantity()), "2,000 EUR do not pay 20 pieces plus 12.40 EUR");
        assertTrue(Money.eur("1912.40").sameValue(comparison.outlay().orElseThrow()));
        assertTrue(Money.eur("87.60").sameValue(comparison.remainingBudget().orElseThrow()));
        assertTrue(Money.eur("-26.70").sameValue(comparison.immediateExit().orElseThrow()), "19 × −0.10 − 12.40 − 12.40");
        // 19p − 12.40 − 1912.40 ≥ 0 needs p ≥ 101.3053.
        assertPrice("101.31", comparison.breakEven().bid());
        assertPrice("101.84", comparison.target("10").orElseThrow().bid());
    }

    @Test void manualFiguresReplaceTheTariffAndADeviatingPreviewIsFlagged() {
        EtfTradeCosts costs = new EtfTradeCosts(costs(request -> FeeQuote.unknown("", "Tarif nicht geprüft.")), List::of);
        EtfCostComparison comparison = costs.compare(new EtfTradeCosts.Request(product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), TRADEGATE,
                new BigDecimal("100.00"), new BigDecimal("99.90"), Money.eur("2000"), TARGETS, PriceGrid.uniform("0.01"), "comdirect", "", NOW,
                Money.eur("0"), Money.eur("12.40"),
                new EtfOrderCostPreview.Answer(java.util.Optional.of(Money.eur("3.90")), java.util.Optional.empty(), "", NOW)));
        assertPrice("100.62", comparison.breakEven().bid());
        assertTrue(Finding.contains(comparison.findings(), EtfTradeCosts.PREVIEW_DEVIATION));
        assertTrue(Finding.contains(comparison.breakEven().fee().notes(), Finding.Codes.FEE_ESTIMATED));
    }

    private static final Listing NEW_YORK = new Listing(new ListingId("DEMO-USD"), "DEMO-1", "NYS", "NYSE", "USD", BigDecimal.ONE);

    private static EtfCostComparison abroad(EtfTradeCosts costs, Listing listing, String ask, String bid) {
        return costs.compare(new EtfTradeCosts.Request(product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), listing, new BigDecimal(ask),
                new BigDecimal(bid), Money.eur("2000"), TARGETS, PriceGrid.uniform("0.01"), "comdirect", "", NOW, null, null, null));
    }

    @Test void aVenueInDollarsIsComparedInEurosAtThePresentRate() {
        var rates = TestRates.constant(Clock.fixed(NOW, ZoneOffset.UTC), "USD", 1.25);
        EtfCostComparison comparison = abroad(new EtfTradeCosts(costs(request -> {
            assertEquals("EUR", request.volume().currency(), "the tariff sees the volume in the settlement currency");
            return sample(request);
        }), List::of, rates), NEW_YORK, "100.00", "99.90");

        // One piece costs 80 euros: 25 pieces for 2,000 euros. A step of a dollar is worth 25 × 0.80 = 20 euros.
        assertEquals(0, new BigDecimal("25").compareTo(comparison.quantity()));
        assertTrue(Money.eur("2000").sameValue(comparison.purchaseVolume()));
        assertTrue(Money.eur("-14.40").sameValue(comparison.immediateExit().orElseThrow()), "25 × (99.90 − 100.00) × 0.80 − 12.40");
        assertPrice("100.62", comparison.breakEven().bid());
        assertPrice("101.12", comparison.target("10").orElseThrow().bid());
        assertPrice("103.12", comparison.target("50").orElseThrow().bid());
        assertTrue(comparison.findings().stream().anyMatch(finding -> finding.code().equals(CurrencyNotes.CONVERTED)
                && finding.message().contains("1 EUR = 1,2500 USD")), comparison.findings().toString());
        assertFalse(Finding.contains(comparison.findings(), Finding.Codes.FX_MISSING));
    }

    @Test void withoutAnyFeeTheBreakEvenIsThePurchasePriceAlsoAcrossCurrencies() {
        // 1.0662 dollars per euro: the euro price of a piece has no finite decimals.
        var rates = TestRates.constant(Clock.fixed(NOW, ZoneOffset.UTC), "USD", 1.0662);
        EtfCostComparison comparison = abroad(new EtfTradeCosts(costs(request -> flat("0")), List::of, rates), NEW_YORK, "103.37", "103.36");
        assertPrice("103.37", comparison.breakEven().bid());
        assertEquals(0, new BigDecimal("20").compareTo(comparison.quantity()), "2,000 / 96.95 = 20.6");
    }

    @Test void penceAreHundredthsOfAPound() {
        var rates = TestRates.constant(Clock.fixed(NOW, ZoneOffset.UTC), "GBP", 0.80);
        Listing london = new Listing(new ListingId("DEMO-GBX"), "DEMO-1", "LSE", "London", "GBp", BigDecimal.ONE);
        EtfCostComparison comparison = abroad(new EtfTradeCosts(costs(EtfTradeCostsTest::sample), List::of, rates), london, "8000", "7990");
        assertEquals(0, new BigDecimal("20").compareTo(comparison.quantity()), "80 pounds are 100 euros");
        assertTrue(Money.eur("-14.90").sameValue(comparison.immediateExit().orElseThrow()), "10 pence are 0.125 euros: 20 × 0.125 and the sale fee");
    }

    @Test void withoutARateNothingIsConvertedSilently() {
        EtfCostComparison comparison = abroad(new EtfTradeCosts(costs(EtfTradeCostsTest::sample), List::of), NEW_YORK, "100.00", "99.90");
        assertTrue(Finding.contains(comparison.findings(), Finding.Codes.FX_MISSING));
        assertTrue(comparison.immediateExit().isEmpty());
        assertEquals(0, comparison.quantity().signum());
    }

    @Test void aBudgetBelowOnePieceIsExplained() {
        EtfCostComparison comparison = new EtfTradeCosts(costs(request -> flat("12.40")), List::of).compare(new EtfTradeCosts.Request(
                product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), TRADEGATE, new BigDecimal("100.00"), new BigDecimal("99.90"),
                Money.eur("105"), TARGETS, PriceGrid.uniform("0.01"), "comdirect", "", NOW, null, null, null));
        assertEquals(0, comparison.quantity().signum());
        assertTrue(Finding.contains(comparison.findings(), EtfTradeCosts.BUDGET_TOO_SMALL));
    }
}
