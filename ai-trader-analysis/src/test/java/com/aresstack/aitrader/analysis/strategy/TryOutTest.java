package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.evidence.ExpectedFluctuation;
import com.aresstack.aitrader.domain.evidence.TypicalWarrant;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.ReviewCosts;
import com.aresstack.aitrader.domain.trading.strategy.ReviewRequest;
import com.aresstack.aitrader.domain.trading.strategy.ReviewTrade;
import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import com.aresstack.aitrader.domain.trading.strategy.TryOut;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One strategy with the user's own stop, target and holding time, with the share and with a warrant on it. */
class TryOutTest {
    /** Buys after three rising closes. */
    private static final String RISING = CatalogStrategyIds.CONSECUTIVE_UP_DOWN;
    private static final LocalDate START = LocalDate.of(2024, 1, 1);
    private static final ReviewCosts HALF_PERCENT = new ReviewCosts(0.5, 0.5, false, "");
    private static final SellRules NOTHING = new SellRules(false, 0, 0, 0);

    private final List<Candle> bars = new ArrayList<>();

    private void day(double open, double high, double low, double close) {
        bars.add(new Candle(date(bars.size()).atTime(LocalTime.of(9, 0)).atZone(TradingFixtures.ZONE).toInstant(), n(open), n(high), n(low), n(close), 1000L));
    }

    private void quiet(int days, double price) {
        for (int i = 0; i < days; i++) day(price, price + 0.2, price - 0.2, price);
    }

    private static BigDecimal n(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static LocalDate date(int i) {
        return START.plusDays(i / 5 * 7L + i % 5);
    }

    private static LocalDate dayOf(Instant instant) {
        return instant.atZone(TradingFixtures.ZONE).toLocalDate();
    }

    /** Seventy quiet days and three rising ones; the next day is the 73rd and opens at 104, there it is bought. */
    private void boughtAt104() {
        quiet(70, 100);
        day(100, 101.2, 99.8, 101);
        day(101, 102.2, 100.8, 102);
        day(102, 103.2, 101.8, 103);
        day(104, 104.4, 103.8, 104);
    }

    private ReviewRequest request(int days, ReviewCosts costs, SellRules rules, ReviewCosts warrant) {
        List<Candle> known = bars.subList(0, days);
        Instant evening = known.get(known.size() - 1).time().plusSeconds(10 * 3600);
        BarSeries series = BarSeries.ofClosed(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, TradingFixtures.ZONE, known,
                "Test", DataQuality.STALE, evening);
        return new ReviewRequest(series, START, null, evening, costs, Optional.empty(), Map.of(), rules, Optional.ofNullable(warrant));
    }

    private TryOut tryOut(SellRules rules) {
        return Scenario.ENGINE.tryOut(request(bars.size(), ReviewCosts.NONE, rules, null), RISING);
    }

    private ReviewTrade only(SellRules rules) {
        List<ReviewTrade> trades = tryOut(rules).trial().orElseThrow().trades();
        assertEquals(1, trades.size(), trades.toString());
        return trades.get(0);
    }

    @Test void aStopSellsWithinTheDayAndAGapBelowItSellsLower() {
        boughtAt104();
        day(104, 104.2, 98, 100);
        quiet(20, 100);
        ReviewTrade stopped = only(new SellRules(false, 5, 0, 0));
        assertEquals(date(74), dayOf(stopped.soldAt()));
        assertEquals(98.8, stopped.sellPrice().doubleValue(), 1e-9, "5 % below 104, not the low of the day");
        assertEquals("Stopp erreicht", stopped.sellReason());

        bars.subList(74, bars.size()).clear();
        day(95, 96, 94, 95.5);
        quiet(20, 95.5);
        ReviewTrade gap = only(new SellRules(false, 5, 0, 0));
        assertEquals(95, gap.sellPrice().doubleValue(), 1e-9, "nobody paid more than the opening price that day");
        assertEquals((95 / 104.0 - 1) * 100, gap.result(), 1e-9);
    }

    @Test void aTargetSellsAtItsPriceAndAGapAboveItSellsHigher() {
        boughtAt104();
        day(105, 116, 104.5, 110);
        quiet(20, 110);
        ReviewTrade hit = only(new SellRules(false, 0, 10, 0));
        assertEquals(114.4, hit.sellPrice().doubleValue(), 1e-9);
        assertEquals("Ziel erreicht", hit.sellReason());

        bars.subList(74, bars.size()).clear();
        day(120, 121, 100, 101);
        quiet(20, 101);
        ReviewTrade gap = only(new SellRules(false, 3, 10, 0));
        assertEquals(120, gap.sellPrice().doubleValue(), 1e-9, "it opens above the target, the fall afterwards comes too late");
        assertEquals("Ziel erreicht", gap.sellReason());
    }

    @Test void whenADayReachesBothTheWorseOneCounts() {
        boughtAt104();
        day(104, 116, 98, 110);
        quiet(20, 110);
        ReviewTrade both = only(new SellRules(false, 5, 10, 0));
        assertEquals("Stopp erreicht", both.sellReason());
        assertEquals(98.8, both.sellPrice().doubleValue(), 1e-9);
    }

    @Test void afterTheHoldingTimeItIsSoldWithTheNextOpening() {
        boughtAt104();
        quiet(30, 105);
        ReviewTrade out = only(new SellRules(false, 0, 0, 5));
        assertEquals("Zeit um", out.sellReason());
        assertEquals(date(73), dayOf(out.boughtAt()));
        assertEquals(date(78), dayOf(out.soldAt()), "five trading days later");
        assertEquals(105, out.sellPrice().doubleValue(), 1e-9);
    }

    @Test void withoutAnyRuleNothingIsEverSold() {
        boughtAt104();
        for (int i = 0; i < 6; i++) day(104 - i, 104.2 - i, 102.8 - i, 103 - i);
        quiet(10, 98);
        assertEquals("Mehrere Tage im Minus", only(SellRules.OWN).sellReason(), "the strategy itself sells on three falling closes");
        ReviewTrade held = only(NOTHING);
        assertTrue(held.open());
        assertEquals((98 / 104.0 - 1) * 100, tryOut(NOTHING).trial().orElseThrow().result(), 1e-9);
        assertEquals("Verkauft wird nie.", tryOut(NOTHING).trial().orElseThrow().sellRule());
    }

    @Test void theRuleIsOneSentence() {
        boughtAt104();
        quiet(10, 104);
        assertEquals("Verkauft wird beim Gegensignal „Mehrere Tage im Minus“.", rule(SellRules.OWN));
        assertEquals("Verkauft wird 6,3 % unter dem Kaufkurs, 10 % darüber, nach 20 Börsentagen oder beim Gegensignal „Mehrere Tage im Minus“.",
                rule(new SellRules(true, 6.3, 10, 20)));
        assertEquals("Verkauft wird 10 % über dem Kaufkurs oder nach einem Börsentag.", rule(new SellRules(false, 0, 10, 1)));
        assertEquals("Verkauft wird in der Mitte seiner üblichen Spanne oder mit einem mitwandernden Stopp.",
                Scenario.ENGINE.tryOut(request(bars.size(), ReviewCosts.NONE, SellRules.OWN, null), StrategyIds.S3_BAND_REVERSION).trial().orElseThrow().sellRule());
        assertEquals("Verkauft wird 5 % unter dem Kaufkurs der Aktie, spätestens einen Monat vor dem Ende der Laufzeit.", ruleOfAWarrant(new SellRules(false, 5, 0, 0)));
        assertEquals("Verkauft wird erst einen Monat vor dem Ende der Laufzeit.", ruleOfAWarrant(NOTHING));
        assertEquals("Verkauft wird nie.", rule(NOTHING));
        assertThrows(IllegalArgumentException.class, () -> new SellRules(true, 100, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new SellRules(true, Double.NaN, 0, 0));
    }

    private String rule(SellRules rules) {
        return tryOut(rules).trial().orElseThrow().sellRule();
    }

    private String ruleOfAWarrant(SellRules rules) {
        return Scenario.ENGINE.tryOut(request(bars.size(), ReviewCosts.NONE, rules, ReviewCosts.NONE), RISING).trial().orElseThrow().sellRule();
    }

    private void wander(int days) {
        Random random = new Random(7);
        double price = 100;
        for (int i = 0; i < days; i++) {
            double open = price * (1 + (random.nextDouble() - 0.5) * 0.01);
            price = open * (1 + (random.nextDouble() - 0.495) * 0.05);
            day(open, Math.max(open, price) * (1 + random.nextDouble() * 0.01), Math.min(open, price) * (1 - random.nextDouble() * 0.01), price);
        }
    }

    /** The money day by day, the review of all strategies and every other limit tell the same story. */
    @Test void everyFigureComesFromTheSameCalculation() {
        wander(420);
        for (ReviewCosts warrant : new ReviewCosts[] {null, new ReviewCosts(0.4, 0.4, false, "")}) {
            SellRules rules = new SellRules(true, 8, 12.5, 20);
            ReviewRequest request = request(420, HALF_PERCENT, rules, warrant);
            TryOut close = Scenario.ENGINE.tryOut(request, RISING);
            StrategyReview all = Scenario.ENGINE.review(request);
            StrategyTrial trial = close.trial().orElseThrow();
            assertTrue(close.complete());
            assertEquals(all.trial(RISING).orElseThrow(), trial);
            assertEquals(all.hold(), close.review().hold());
            assertEquals(warrant != null, close.warrant());
            // Whatever is bought, the share decides whether the strategy is any good.
            assertEquals(Scenario.ENGINE.tryOut(request(420, HALF_PERCENT, rules, null), RISING).trial().orElseThrow(), close.share());
            assertEquals(close.review().proven(close.share()), close.proven());

            assertEquals(close.days().size(), close.money().size());
            assertEquals(all.from(), close.days().get(0));
            assertEquals(all.to(), close.days().getLast());
            assertEquals(trial.result(), close.money().getLast(), 1e-9);
            assertEquals(all.hold(), close.held().getLast(), 1e-9);

            assertEquals(List.of(0.0, 3.0, 5.0, 8.0, 12.0, 20.0), values(close, SellRules.Limit.STOP));
            assertEquals(List.of(0.0, 5.0, 10.0, 12.5, 15.0, 25.0, 40.0), values(close, SellRules.Limit.TARGET), "the value in use is always among them");
            for (TryOut.Variation variation : close.variations()) {
                StrategyTrial same = Scenario.ENGINE.tryOut(request(420, HALF_PERCENT, rules.with(variation.limit(), variation.value()), warrant), RISING).trial().orElseThrow();
                assertEquals(same.result(), variation.result(), 1e-9, variation.toString());
                assertEquals(same.closed(), variation.closed());
                assertEquals(same.won(), variation.won());
            }
            TryOut.Variation tight = close.variations(SellRules.Limit.STOP).get(1), wide = close.variations(SellRules.Limit.STOP).getLast();
            assertTrue(tight.ended() > wide.ended(), "a tight stop ends more purchases: " + tight + ", " + wide);
            assertEquals(0, close.variations(SellRules.Limit.STOP).getFirst().ended());
            List<TryOut.Variation> own = close.variations(SellRules.Limit.OWN_WAY);
            assertEquals(List.of(1.0, 0.0), values(close, SellRules.Limit.OWN_WAY));
            assertEquals(trial.trades().stream().filter(trade -> trade.sellReason().equals("Mehrere Tage im Minus")).count(), own.getFirst().ended());
            assertTrue(own.getFirst().ended() > 0 && own.getLast().ended() == 0, own.toString());
        }
    }

    private static List<Double> values(TryOut close, SellRules.Limit limit) {
        return close.variations(limit).stream().map(TryOut.Variation::value).toList();
    }

    @Test void warrantsTakeTheSameStakeEveryTimeAndCostWhatTheTypicalOneCosts() {
        wander(420);
        ReviewCosts fees = new ReviewCosts(0.4, 0.4, false, "");
        SellRules rules = new SellRules(false, 0, 0, 10);
        TryOut close = Scenario.ENGINE.tryOut(request(420, HALF_PERCENT, rules, fees), RISING);
        StrategyTrial trial = close.trial().orElseThrow();
        assertTrue(trial.closed() > 10, "purchases: " + trial.closed());
        assertEquals(trial.trades().stream().mapToDouble(ReviewTrade::result).sum(), trial.result(), 1e-6);
        assertEquals(new TypicalWarrant(10).term(), close.warrantTerm());

        float[] prices = new float[bars.size()];
        for (int i = 0; i < prices.length; i++) prices[i] = bars.get(i).close().floatValue();
        float[] expected = ExpectedFluctuation.of(prices);
        ReviewTrade first = trial.trades().get(0);
        List<Instant> times = bars.stream().map(Candle::time).toList();
        int bought = times.indexOf(first.boughtAt()), sold = times.indexOf(first.soldAt());
        assertEquals(10, sold - bought);
        double move = (first.sellPrice().doubleValue() / first.buyPrice().doubleValue() - 1) * 100;
        double price = new TypicalWarrant(10).result(move, expected[bought - 1], expected[sold - 1], 10);
        assertEquals(((1 + price / 100) * 0.996 / 1.004 - 1) * 100, first.result(), 1e-6);

        // The same purchases with the share, so the leverage shows.
        List<ReviewTrade> shares = Scenario.ENGINE.tryOut(request(420, HALF_PERCENT, rules, null), RISING).trial().orElseThrow().trades();
        assertEquals(shares.stream().map(ReviewTrade::boughtAt).toList(), trial.trades().stream().map(ReviewTrade::boughtAt).toList());
        double biggest = shares.stream().mapToDouble(trade -> Math.abs(trade.result())).max().orElseThrow();
        assertTrue(trial.trades().stream().mapToDouble(trade -> Math.abs(trade.result())).max().orElseThrow() > 3 * biggest);
    }

    @Test void aWarrantIsNotHeldIntoItsLastWeeks() {
        boughtAt104();
        quiet(200, 104);
        TryOut close = Scenario.ENGINE.tryOut(request(bars.size(), ReviewCosts.NONE, NOTHING, ReviewCosts.NONE), RISING);
        ReviewTrade sold = close.trial().orElseThrow().trades().get(0);
        assertEquals("Laufzeit fast um", sold.sellReason());
        long held = java.time.temporal.ChronoUnit.DAYS.between(dayOf(sold.boughtAt()), dayOf(sold.soldAt()));
        assertTrue(close.warrantTerm() - held >= 28 && close.warrantTerm() - held <= 34, "days left: " + (close.warrantTerm() - held));
        assertTrue(sold.result() < -20, "time costs money although the price stood still: " + sold.result());
    }

    @Test void noLaterDayChangesWhatWasDecidedBefore() {
        wander(420);
        SellRules rules = new SellRules(true, 6, 9, 15);
        for (ReviewCosts warrant : new ReviewCosts[] {null, HALF_PERCENT}) {
            List<ReviewTrade> whole = Scenario.ENGINE.tryOut(request(420, HALF_PERCENT, rules, warrant), RISING).trial().orElseThrow().trades();
            for (int cut : new int[] {200, 290, 351}) {
                List<ReviewTrade> then = Scenario.ENGINE.tryOut(request(cut, HALF_PERCENT, rules, warrant), RISING).trial().orElseThrow().trades().stream()
                        .filter(trade -> !trade.open()).toList();
                assertFalse(then.isEmpty());
                assertEquals(then, whole.subList(0, then.size()), "at day " + cut);
            }
        }
    }

    @Test void withoutPricesOrWithoutAPastItSaysWhy() {
        quiet(1, 100);
        TryOut none = tryOut(SellRules.OWN);
        assertFalse(none.complete());
        assertTrue(none.trial().orElseThrow().note().contains("keine Tageskurse"));
        quiet(90, 100);
        TryOut rebound = Scenario.ENGINE.tryOut(request(bars.size(), ReviewCosts.NONE, SellRules.OWN, null), StrategyIds.S1_EVENT_REBOUND);
        assertFalse(rebound.complete());
        assertTrue(rebound.trial().orElseThrow().note().contains("Handelsplan"));
        assertThrows(IllegalArgumentException.class, () -> Scenario.ENGINE.tryOut(request(bars.size(), ReviewCosts.NONE, SellRules.OWN, null), StrategyIds.E4_ATR_TRAIL));
    }
}
