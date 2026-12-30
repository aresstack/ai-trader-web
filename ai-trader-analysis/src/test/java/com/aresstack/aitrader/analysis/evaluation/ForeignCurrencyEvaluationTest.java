package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.history.HistoryFixtures;
import com.aresstack.aitrader.analysis.TestRates;
import com.aresstack.aitrader.analysis.derivative.DerivativeModule;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.RunStore;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.history.TradeHistoryStore;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.ShadowPosition;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Replays and the real history when the prices, the terms or the bookings are not in euros. All rates are invented. */
class ForeignCurrencyEvaluationTest {
    private static final Instant FIRST = Instant.parse("2026-01-05T08:00:00Z");
    private static final Listing DOLLARS = new Listing(new ListingId("DEMO-US.NYSE"), "DEMO-US", "NYSE", "Demo New York", "USD", BigDecimal.ONE);
    /** Buys at the open of bar 3 (104) and sells at the open of bar 6 (97), see {@link ReplayEvaluationTest}. */
    private static final String[][] PATH = {
            {"100", "101", "99", "100"}, {"100", "101", "99", "100"}, {"100", "104", "100", "103"}, {"104", "106", "103", "105"},
            {"105", "107", "104", "106"}, {"106", "106", "97", "98"}, {"97", "98", "95", "96"}, {"96", "97", "95", "96"}};

    private final TestMarket market = new TestMarket().listing(DOLLARS);
    private final RunStore store = RunStore.inMemory();
    private Instant now = TradingFixtures.NOW;
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return TradingFixtures.ZONE; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };

    private Evaluation evaluation(CurrencyRates rates) {
        return new ReplayEvaluation(TradingEnvironment.forTest(TradingMode.DEMO, clock), store, market, TestMarket.flatFee("1"),
                DerivativeAnalysis.unavailable("test"), new TestStrategies(), TradePlans.unavailable("test"), TradeHistory.unavailable("test"), rates);
    }

    private static RunSpec spec(RunSpec.Kind kind, Listing listing) {
        StrategySpec entry = TestStrategies.spec(TestStrategies.CROSS_UP, Map.of("above", "102"));
        StrategySpec stop = TestStrategies.spec(TestStrategies.STOP, Map.of("below", "99"));
        return new RunSpec(kind, RunSpec.ResearchQuestion.TIMING, "", listing.id().value(), entry, List.of(stop), null, null, FIRST, null,
                Money.eur("1000"), "buy-and-hold", BigDecimal.ZERO, TradingFixtures.TARIFF_VERSION, "", RunSpec.SizeRule.FIXED_BUDGET);
    }

    private void days(Listing listing, int count) {
        market.bars(listing, AggregationPeriod.ONE_DAY, TradingFixtures.candles(FIRST, AggregationPeriod.ONE_DAY, java.util.Arrays.copyOf(PATH, count)));
    }

    private static void assertEuros(String expected, Money actual) {
        assertTrue(Money.eur(expected).sameValue(actual), () -> "expected " + expected + " EUR but was " + actual);
    }

    private static String text(List<Finding> findings, String code) {
        return findings.stream().filter(finding -> finding.code().equals(code)).map(Finding::message).findFirst().orElse("");
    }

    // ── Replays ─────────────────────────────────────────────────

    @Test void aRunInDollarsSpendsEurosAndCountsInEuros() {
        days(DOLLARS, 8);
        Evaluation evaluation = evaluation(TestRates.constant(clock, "USD", 1.25));

        SimulationRun run = evaluation.start(spec(RunSpec.Kind.REPLAY, DOLLARS));

        SimulatedTrade trade = evaluation.trades(run.id()).get(0);
        // 104 dollars are 83.20 euros: 1,000 euros buy twelve pieces for 998.40 plus 1 euro; the price stays in dollars.
        assertEquals(0, new BigDecimal("12").compareTo(trade.entries().get(0).quantity()));
        assertEquals(0, new BigDecimal("104").compareTo(trade.entries().get(0).price()));
        assertTrue(new Money(new BigDecimal("1.25"), "USD").sameValue(trade.entries().get(0).fee().total().orElseThrow()));
        // Sold for 12 × 97 = 1,164 dollars, 931.20 euros, minus 1 euro.
        assertEuros("-69.20", trade.result().orElseThrow());
        PerformanceReport report = evaluation.report(run.id());
        assertEuros("-69.20", report.netProfit());
        assertEuros("999.40", report.capitalBound().orElseThrow());
        assertEuros("-40", report.benchmark().orElseThrow());
        assertEquals("Gehandelt wird in USD, gerechnet in EUR: jeder Kauf und jeder Verkauf mit dem Wechselkurs seines Tages.",
                text(report.findings(), CurrencyNotes.CONVERTED));
        assertEquals("Ergebnis geteilt: Kurs −69,20 EUR, Währung +0,00 EUR (US-Dollar).", text(trade.findings(), CurrencyNotes.EFFECT));
    }

    @Test void whatTheDollarDidStandsApartFromWhatThePriceDid() {
        days(DOLLARS, 8);
        // The dollar rises by a quarter between the purchase on 8 January and the sale on 11 January.
        Evaluation evaluation = evaluation(TestRates.stepped(clock, "USD", Map.of(LocalDate.of(2025, 1, 1), 1.25, LocalDate.of(2026, 1, 11), 1.0)));

        SimulationRun run = evaluation.start(spec(RunSpec.Kind.REPLAY, DOLLARS));

        SimulatedTrade trade = evaluation.trades(run.id()).get(0);
        // Paid 999.40 euros, received 1,164 − 1: the dollar made 999.40 × 25 % = 249.85, the price the rest.
        assertEuros("163.60", trade.result().orElseThrow());
        assertEquals(SimulatedTrade.Outcome.WIN, trade.outcome());
        String split = "Ergebnis geteilt: Kurs −86,25 EUR, Währung +249,85 EUR (US-Dollar).";
        assertEquals(split, text(trade.findings(), CurrencyNotes.EFFECT));
        PerformanceReport report = evaluation.report(run.id());
        assertEquals(split, text(report.findings(), CurrencyNotes.EFFECT));
        // Held from 100 dollars at 1.25 (80 euros) to 96 dollars at 1.00 (96 euros).
        assertEuros("200", report.benchmark().orElseThrow());
    }

    @Test void withoutRatesTheRunCountsInDollarsAndIsCalculatedAgainOnceThereAreSome() {
        days(DOLLARS, 8);
        SimulationRun without = evaluation(CurrencyRates.none()).start(spec(RunSpec.Kind.REPLAY, DOLLARS));

        PerformanceReport before = evaluation(CurrencyRates.none()).report(without.id());
        assertTrue(text(before.findings(), Finding.Codes.FX_MISSING).startsWith("Gerechnet wird in USD statt in EUR"), before.findings()::toString);
        // The euro fee cannot be taken off dollars: no result is claimed.
        assertEquals(SimulatedTrade.Outcome.INDETERMINATE, store.trades(without.id()).get(0).outcome());

        Evaluation later = evaluation(TestRates.constant(clock, "USD", 1.25));
        SimulationRun again = later.start(spec(RunSpec.Kind.REPLAY, DOLLARS));

        assertEquals(without.id(), again.id());
        assertEquals(without.createdAt(), again.createdAt());
        assertEuros("-69.20", later.report(again.id()).netProfit());
        assertFalse(Finding.contains(later.report(again.id()).findings(), Finding.Codes.FX_MISSING));
    }

    @Test void aShadowRunWaitsForTheRateOfANewDayAndLosesNothing() {
        days(DOLLARS, 5);
        now = FIRST.plus(Duration.ofDays(5));
        RunSpec shadow = spec(RunSpec.Kind.LIVE_SHADOW, DOLLARS);
        SimulationRun run = evaluation(TestRates.constant(clock, "USD", 1.25)).start(shadow);
        assertEquals(SimulatedTrade.Outcome.OPEN, store.trades(run.id()).get(0).outcome());

        days(DOLLARS, 8);
        now = FIRST.plus(Duration.ofDays(8));
        Evaluation offline = evaluation(CurrencyRates.none());
        SimulationRun waiting = offline.start(shadow);

        assertEquals(SimulationRun.State.RUNNING, waiting.state());
        assertEquals(run.dataAsOf(), waiting.dataAsOf());
        assertEquals(SimulatedTrade.Outcome.OPEN, store.trades(run.id()).get(0).outcome());

        SimulationRun continued = evaluation(TestRates.constant(clock, "USD", 1.25)).start(shadow);
        assertEuros("-69.20", store.trades(continued.id()).get(0).result().orElseThrow());
    }

    @Test void theShadowPortfolioIsWorthEuros() {
        days(DOLLARS, 5);
        now = FIRST.plus(Duration.ofDays(5));
        market.quote(TradingFixtures.quote(DOLLARS, "110", "110.1"));
        Evaluation evaluation = evaluation(TestRates.constant(clock, "USD", 1.25));
        evaluation.start(spec(RunSpec.Kind.LIVE_SHADOW, DOLLARS));

        ShadowPosition held = evaluation.shadowPortfolio().get(0);

        assertEuros("999.40", held.cost());
        // 12 × 110 dollars at 1.25.
        assertEuros("1056", held.valueAtBid().orElseThrow());
    }

    @Test void anIndexInPointsIsTradedAsIfAPointWereAEuro() {
        Listing index = new Listing(new ListingId("DEMO-IX.IX"), "DEMO-IX", "IX", "Demo-Index", "PKT", BigDecimal.ONE);
        market.listing(index);
        days(index, 8);
        Evaluation evaluation = evaluation(TestRates.constant(clock, "USD", 1.25));

        SimulationRun run = evaluation.start(spec(RunSpec.Kind.REPLAY, index));

        assertEuros("-65", evaluation.report(run.id()).netProfit());
        assertTrue(Finding.contains(evaluation.report(run.id()).findings(), ReplayEvaluation.POINTS_AS_MONEY));
        assertFalse(Finding.contains(evaluation.report(run.id()).findings(), Finding.Codes.FX_MISSING));
    }

    // ── A product on a dollar share ─────────────────────────────

    private static final LocalDate VALUATION = LocalDate.of(2026, 2, 13);

    /** A discount call on a dollar share that pays in euros: strike 90, cap 110 dollars, one tenth of a share. */
    private void dollarProduct(String quanto) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Typ", "Discount Call");
        fields.put("Basiswert", TradingFixtures.UNDERLYING.name());
        fields.put("Basispreis", "90,00 USD");
        fields.put("Cap", "110,00 USD");
        fields.put("Bezugsverhältnis", "0,1");
        fields.put("Bewertungstag", "13.02.2026");
        fields.put("Währung", "EUR");
        fields.put("Quanto", quanto);
        fields.put("Emittent", TradingFixtures.ISSUER);
        market.sheet(new ProductSheet(TradingFixtures.PRODUCT, fields, TradingFixtures.SOURCE, "", TradingFixtures.NOW));
        market.link(UnderlyingLink.unique(TradingFixtures.PRODUCT, new UnderlyingId("WKN:" + TradingFixtures.UNDERLYING.wkn()),
                TradingFixtures.UNDERLYING, TradingFixtures.SOURCE));
        market.bars(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, TradingFixtures.candles(
                VALUATION.minusDays(1).atTime(9, 0).atZone(TradingFixtures.ZONE).toInstant(), AggregationPeriod.ONE_DAY,
                new String[][] {{"118", "121", "117", "120"}, {"104", "106", "103", "105"}, {"104", "105", "103", "104"}}));
    }

    /** The real position (150 pieces for 350 euros, bought on 2 and 4 February) under another exit. */
    private SimulatedTrade variant(String variant, CurrencyRates rates) {
        TradeHistoryStore trades = TradeHistoryStore.inMemory();
        trades.append(new ArrayList<>(HistoryFixtures.referenceTrades()));
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, clock);
        CostPlanning costs = CostModule.create(environment, TradingFixtures::tariff);
        Evaluation evaluation = new ReplayEvaluation(environment, store, market, costs, DerivativeModule.create(environment, costs),
                new TestStrategies(), TradePlans.unavailable("test"), new ImportedHistory(List.of(), trades, rates), rates);
        SimulationRun run = evaluation.start(new RunSpec(RunSpec.Kind.REPLAY, RunSpec.ResearchQuestion.EXIT, variant, "", null, List.of(), null, null,
                null, null, null, "", BigDecimal.ZERO, "", "", RunSpec.SizeRule.AS_TRADED));
        return evaluation.trades(run.id()).get(0);
    }

    @Test void aProductOnADollarShareIsPaidOutAtTheExchangeRateOfItsValuationDay() {
        dollarProduct("Nein");
        // 1.20 on the valuation day; the rate of the day after and today's play no part.
        CurrencyRates rates = TestRates.stepped(clock, "USD", Map.of(LocalDate.of(2025, 1, 1), 1.0, VALUATION, 1.2, VALUATION.plusDays(1), 1.0));

        SimulatedTrade trade = variant("maturity", rates);

        // (105 − 90) × 0.1 = 1.50 dollars = 1.25 euros per piece; 150 pieces pay 187.50 against 350 euros cost.
        assertEquals(0, new BigDecimal("1.25").compareTo(trade.exits().get(0).price()));
        assertEuros("-162.50", trade.result().orElseThrow());
        assertTrue(text(trade.findings(), CurrencyNotes.CONVERTED).startsWith("Umgerechnet mit 1 EUR = 1,2000 USD (Testkurs vom 13.02.2026)"), trade.findings()::toString);
        // The dollar cost a sixth of the 350 euros invested at 1.00.
        assertEquals("Ergebnis geteilt: Kurs −104,17 EUR, Währung −58,33 EUR (US-Dollar).", text(trade.findings(), CurrencyNotes.EFFECT));
        // The next day closed lower, but at 1.00 the same terms would have paid 1.40.
        assertTrue(text(trade.findings(), ProductLife.TIME_RAN_OUT).contains("1.4"), trade.findings()::toString);
    }

    @Test void onlyAProductWithoutCurrencyHedgeHasACurrencyPart() {
        // The euro rises from 1.00 to 1.25 dollars before the sale at 4 euros on 11 February.
        CurrencyRates rates = TestRates.stepped(clock, "USD", Map.of(LocalDate.of(2025, 1, 1), 1.0, LocalDate.of(2026, 2, 10), 1.25));
        dollarProduct("Nein");
        SimulatedTrade open = variant("full-sale", rates);
        dollarProduct("Ja");
        SimulatedTrade hedged = variant("full-sale;hedged=yes", rates);

        assertEuros("250", open.result().orElseThrow());
        assertEquals("Ergebnis geteilt: Kurs +320,00 EUR, Währung −70,00 EUR (US-Dollar).", text(open.findings(), CurrencyNotes.EFFECT));
        assertEuros("250", hedged.result().orElseThrow());
        assertFalse(Finding.contains(hedged.findings(), CurrencyNotes.EFFECT));
    }

    @Test void withoutTheRateOfTheValuationDayThePayoutStaysOpenAndSaysWhy() {
        dollarProduct("Nein");

        SimulatedTrade trade = variant("maturity", CurrencyRates.none());

        assertEquals(SimulatedTrade.Outcome.INDETERMINATE, trade.outcome());
        assertTrue(text(trade.findings(), Finding.Codes.FX_MISSING).startsWith("Der Wechselkurs des Bewertungstags 2026-02-13 liegt nicht vor."), trade.findings()::toString);
    }

    // ── The real history ────────────────────────────────────────

    private static final InstrumentRef US_SHARE = new InstrumentRef("", "DEMOU1", "US0000000001", "Demo Inc.");

    private static ImportedTrade row(int line, OrderDraft.Side side, String quantity, String price, Money turnover, LocalDate day) {
        ImportSource source = HistoryFixtures.source(ImportSource.Kind.TURNOVER_OVERVIEW, "demo-file-2");
        return new ImportedTrade("row-" + line, source, line, "Demo", US_SHARE, side, new BigDecimal(quantity), new BigDecimal(price), turnover,
                day, null, null, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), "");
    }

    private TradeHistory history(CurrencyRates rates, ImportedTrade... rows) {
        TradeHistoryStore trades = TradeHistoryStore.inMemory();
        trades.append(List.of(rows));
        return new ImportedHistory(List.of(), trades, rates);
    }

    @Test void aRealPositionInAForeignShareShowsWhatTheDollarDid() {
        // Bought for 1,000 euros at 1.00, sold for 990 euros at 1.25: in dollars the share rose from 100 to 123.75.
        CurrencyRates rates = TestRates.stepped(clock, "USD", Map.of(LocalDate.of(2025, 1, 1), 1.0, LocalDate.of(2026, 2, 1), 1.25));
        TradeHistory history = history(rates, row(1, OrderDraft.Side.BUY, "10", "100", Money.eur("1000"), LocalDate.of(2026, 1, 12)),
                row(2, OrderDraft.Side.SELL, "10", "123.75", Money.eur("990"), LocalDate.of(2026, 2, 12)));

        PositionGroup group = history.groups().get(0);

        assertEuros("-10", group.realised());
        assertEquals("Ergebnis geteilt: Kurs +190,00 EUR, Währung −200,00 EUR (US-Dollar).", text(group.findings(), CurrencyNotes.EFFECT));
        assertEquals("Eine Position hängt an einer fremden Währung (US-Dollar): Kurs +190,00 EUR, Währung −200,00 EUR.",
                text(history.report().findings(), CurrencyNotes.EFFECT));
    }

    @Test void rowsBookedInDollarsAreCountedInEurosAtTheirOwnDay() {
        CurrencyRates rates = TestRates.stepped(clock, "USD", Map.of(LocalDate.of(2025, 1, 1), 1.0, LocalDate.of(2026, 2, 1), 1.25));
        ImportedTrade[] rows = {row(1, OrderDraft.Side.BUY, "10", "100", Money.of("1000", "USD"), LocalDate.of(2026, 1, 12)),
                row(2, OrderDraft.Side.SELL, "10", "110", Money.eur("880"), LocalDate.of(2026, 2, 12))};

        TradeHistory history = history(rates, rows);

        assertEuros("-120", history.groups().get(0).realised());
        assertFalse(Finding.contains(history.groups().get(0).findings(), PositionGrouping.CURRENCY_MIXED));
        assertEquals("Umgerechnet mit 1 EUR = 1,0000 USD (Testkurs vom 12.01.2026).", text(history.groups().get(0).findings(), CurrencyNotes.CONVERTED));
        assertEuros("-120", history.report().netProfit());
        // The stored rows keep what the file states.
        assertEquals("USD", history.trades().get(0).turnover().currency());

        TradeHistory without = history(CurrencyRates.none(), rows);
        assertTrue(Finding.contains(without.groups().get(0).findings(), PositionGrouping.CURRENCY_MIXED));
        assertEquals(0, without.report().decided());
    }

    @Test void aLaterPurchaseIsComparedWithTheCostInTheSameCurrency() {
        // 100 dollars were 100 euros, 104 dollars are 80 euros: bought below cost, although the printed price is higher.
        CurrencyRates rates = TestRates.stepped(clock, "USD", Map.of(LocalDate.of(2025, 1, 1), 1.0, LocalDate.of(2026, 2, 1), 1.3));
        TradeHistory history = history(rates, row(1, OrderDraft.Side.BUY, "10", "100", Money.eur("1000"), LocalDate.of(2026, 1, 12)),
                row(2, OrderDraft.Side.BUY, "10", "104", Money.eur("800"), LocalDate.of(2026, 2, 12)));

        assertEquals(PositionGroup.Role.BUY_BELOW_COST, history.groups().get(0).legs().get(1).role());
    }
}
