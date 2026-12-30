package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.strategy.StrategyFixtures;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.ReviewCosts;
import com.aresstack.aitrader.domain.trading.strategy.ReviewRequest;
import com.aresstack.aitrader.domain.trading.strategy.ReviewTrade;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checking all strategies at once: when it buys and sells, what is left after costs, and that no later day has a say. */
class StrategyReviewerTest {
    private static final LocalDate START = LocalDate.of(2024, 1, 1);
    private static final ReviewCosts HALF_PERCENT = new ReviewCosts(0.5, 0.5, false, "");

    private final List<Candle> bars = new ArrayList<>();

    /** One more trading day. */
    private void day(double open, double high, double low, double close) {
        bars.add(new Candle(date(bars.size()).atTime(LocalTime.of(9, 0)).atZone(TradingFixtures.ZONE).toInstant(), n(open), n(high), n(low), n(close), 1000L));
    }

    private void day(double open, double close) {
        day(open, Math.max(open, close) + 0.2, Math.min(open, close) - 0.2, close);
    }

    private void quiet(int days, double price) {
        for (int i = 0; i < days; i++) day(price, price);
    }

    private static BigDecimal n(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    /** The i-th weekday from {@link #START}. */
    private static LocalDate date(int i) {
        return START.plusDays(i / 5 * 7L + i % 5);
    }

    private static LocalDate dayOf(java.time.Instant instant) {
        return instant.atZone(TradingFixtures.ZONE).toLocalDate();
    }

    private StrategyReview review(int days, ReviewCosts costs) {
        return review(days, costs, START, Optional.empty());
    }

    private StrategyReview review(int days, ReviewCosts costs, LocalDate from, Optional<TradePlan> plan) {
        List<Candle> known = bars.subList(0, days);
        // Asked in the evening of the last day: that day is over and counts.
        java.time.Instant evening = known.get(known.size() - 1).time().plusSeconds(10 * 3600);
        BarSeries series = BarSeries.ofClosed(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, TradingFixtures.ZONE, known,
                "Test", DataQuality.STALE, evening);
        return Scenario.ENGINE.review(new ReviewRequest(series, from, null, evening, costs, plan, Map.of()));
    }

    private static StrategyTrial trial(StrategyReview review, String id) {
        return review.trial(id).orElseThrow();
    }

    /** Seventy quiet days, three rising ones, a rise to 110, three falling ones, then quiet again. */
    private void riseAndFall() {
        quiet(70, 100);
        day(100, 101);
        day(101, 102);
        day(102, 103);
        day(104, 105);
        for (int i = 0; i < 5; i++) day(105 + i, 106 + i);
        day(110, 109);
        day(109, 108);
        day(108, 107);
        day(106.5, 106.5);
        quiet(50, 106.5);
    }

    @Test void buysAndSellsAtTheOpeningPriceAfterTheSignalAndTakesTheCostsOff() {
        riseAndFall();
        StrategyReview review = review(bars.size(), HALF_PERCENT);
        StrategyTrial trial = trial(review, CatalogStrategyIds.CONSECUTIVE_UP_DOWN);

        assertEquals(1, trial.trades().size());
        ReviewTrade trade = trial.trades().get(0);
        assertEquals(date(72), dayOf(trade.signalAt()));
        assertEquals(date(73), dayOf(trade.boughtAt()));
        assertEquals(0, new BigDecimal("104").compareTo(trade.buyPrice()));
        // The third falling close is day 81; it is sold at the next opening price.
        assertEquals(date(82), dayOf(trade.soldAt()));
        assertEquals(0, new BigDecimal("106.5").compareTo(trade.sellPrice()));
        double left = (106.5 * 0.995 / (104 * 1.005) - 1) * 100;
        assertEquals(left, trade.result(), 1e-9);
        assertEquals(left, trial.result(), 1e-9);
        assertEquals(1, trial.closed());
        assertEquals(1, trial.won());
        assertEquals(StrategyTrial.State.WAIT, trial.state());
        assertTrue(trial.sellRule().contains("Mehrere Tage im Minus"), trial.sellRule());
        assertEquals("Mehrere Tage im Minus", trade.sellReason());
        // Nine days held of all days the check may trade on.
        assertEquals(100.0 * 9 / (bars.size() - StrategyReviewer.WARM_UP), trial.invested(), 1e-9);
        // The way down from the highest close at 110 to the sale at 106.50.
        assertEquals(100 * (1 - 106.5 / 110), trial.setback(), 1e-9);

        // Holding starts on the first day a strategy could have bought, with the same costs.
        assertEquals(date(StrategyReviewer.WARM_UP), review.from());
        assertEquals(date(bars.size() - 1), review.to());
        assertEquals((106.5 * 0.995 / (100 * 1.005) - 1) * 100, review.hold(), 1e-9);
        assertEquals(100 * (1 - 106.5 / 110), review.holdSetback(), 1e-9);

        // In the first half it was bought later than holding, in the second nobody earned anything.
        assertEquals((106.5 * 0.995 / (104 * 1.005) - 106.5 * 0.995 / (100 * 1.005)) * 100, trial.halves().first(), 1e-9);
        assertEquals(0, trial.halves().second(), 1e-9);
        assertEquals(Scenario.ENGINE.defaults(CatalogStrategyIds.exitOf(CatalogStrategyIds.CONSECUTIVE_UP_DOWN)), Scenario.ENGINE.exitFor(trial.spec()), "a plan sells like the check does");
        assertEquals(StrategyIds.E4_ATR_TRAIL, Scenario.ENGINE.exitFor(Scenario.ENGINE.defaults(StrategyIds.S2_TREND_PULLBACK).orElseThrow()).orElseThrow().strategyId());
    }

    @Test void saysWhatTheLastDayMeans() {
        riseAndFall();
        String id = CatalogStrategyIds.CONSECUTIVE_UP_DOWN;
        assertEquals(StrategyTrial.State.WAIT, trial(review(72, HALF_PERCENT), id).state());

        StrategyTrial buy = trial(review(73, HALF_PERCENT), id);
        assertEquals(StrategyTrial.State.BUY, buy.state());
        assertEquals(date(72), dayOf(buy.since()));
        assertEquals(0, new BigDecimal("103").compareTo(buy.price()));
        assertTrue(buy.trades().isEmpty(), "nothing is bought before the next day opens");
        assertEquals(List.of(id), review(73, HALF_PERCENT).buying().stream().map(found -> found.strategy().id())
                .filter(id::equals).toList());

        StrategyTrial held = trial(review(76, ReviewCosts.NONE), id);
        assertEquals(StrategyTrial.State.HOLD, held.state());
        assertEquals(date(73), dayOf(held.since()));
        assertTrue(held.open().orElseThrow().open());
        assertEquals(0, held.closed());
        // Bought at 104, last close 107.
        assertEquals((107 / 104.0 - 1) * 100, held.result(), 1e-9);

        StrategyTrial sell = trial(review(82, ReviewCosts.NONE), id);
        assertEquals(StrategyTrial.State.SELL, sell.state());
        assertEquals(date(81), dayOf(sell.since()));
        assertEquals(StrategyTrial.State.WAIT, trial(review(83, ReviewCosts.NONE), id).state());

        // The selling strategies are known too, whether anything was bought or not.
        String exit = CatalogStrategyIds.exitOf(id);
        assertTrue(review(81, ReviewCosts.NONE).lastSell(exit).isEmpty());
        assertEquals(0, new BigDecimal("107").compareTo(review(82, ReviewCosts.NONE).lastSell(exit).orElseThrow().referencePrice()));
        assertEquals(CatalogStrategyIds.entries().stream().map(CatalogStrategyIds::exitOf).collect(java.util.stream.Collectors.toSet()),
                review(82, ReviewCosts.NONE).sells().keySet());
        assertEquals(java.util.Optional.of(id), CatalogStrategyIds.entryOf(exit));
        assertTrue(CatalogStrategyIds.entryOf(StrategyIds.E4_ATR_TRAIL).isEmpty());
    }

    @Test void aPurchaseCountsOnlyFromTheChosenDay() {
        riseAndFall();
        StrategyTrial later = trial(review(bars.size(), HALF_PERCENT, date(74), Optional.empty()), CatalogStrategyIds.CONSECUTIVE_UP_DOWN);
        assertTrue(later.trades().stream().noneMatch(trade -> dayOf(trade.boughtAt()).isBefore(date(74))), "the purchase of day 73 lies before the period");
        assertEquals(date(74), review(bars.size(), HALF_PERCENT, date(74), Optional.empty()).from());
    }

    @Test void theReturnIntoTheUsualRangeSellsInTheMiddleOfIt() {
        for (int i = 0; i < 90; i++) day(100, 100 + (i % 2 == 0 ? 0.3 : -0.3));
        day(99, 99.2, 96.8, 97);
        day(97.2, 99.4, 97, 99.2);
        day(99.3, 101, 99.2, 100.8);
        quiet(20, 100.8);
        StrategyTrial trial = trial(review(bars.size(), ReviewCosts.NONE), StrategyIds.S3_BAND_REVERSION);
        ReviewTrade trade = trial.trades().stream().filter(found -> dayOf(found.boughtAt()).equals(date(92))).findFirst().orElseThrow();
        assertEquals("Ziel erreicht", trade.sellReason());
        assertEquals(date(92), dayOf(trade.soldAt()));
        assertTrue(trade.sellPrice().doubleValue() > 99.5 && trade.sellPrice().doubleValue() < 100, "middle of the range: " + trade.sellPrice());
        assertTrue(trade.won());
    }

    @Test void aStrategyWithoutItsOwnExitSellsWithTheTrailingStop() {
        double price = 100;
        for (int i = 0; i < 110; i++, price += 0.4) day(price, price + 0.8, price - 0.4, price + 0.4);
        // Two weak days against the trend and the day that turns up again.
        for (int i = 0; i < 2; i++, price -= 1.5) day(price, price + 0.2, price - 1.7, price - 1.5);
        for (int i = 0; i < 25; i++, price += 0.8) day(price, price + 1, price - 0.2, price + 0.8);
        int crash = bars.size();
        day(price, price + 0.2, price - 15, price - 14);
        price -= 14;
        quiet(10, price);
        StrategyTrial trial = trial(review(bars.size(), ReviewCosts.NONE), StrategyIds.S2_TREND_PULLBACK);
        ReviewTrade trade = trial.trades().stream().filter(found -> !found.open()).reduce((first, second) -> second).orElseThrow();
        assertEquals(date(crash + 1), dayOf(trade.soldAt()), "sold at the first opening price after the close below the stop");
        assertEquals("Mitwandernder Stopp", trade.sellReason());
        assertTrue(trial.sellRule().contains("mitwandernden Stopp"), trial.sellRule());
    }

    /** Days without any plan, wild enough for most strategies to do something. */
    private void wander(int days) {
        Random random = new Random(7);
        double price = 100;
        for (int i = 0; i < days; i++) {
            double open = price * (1 + (random.nextDouble() - 0.5) * 0.01);
            price = open * (1 + (random.nextDouble() - 0.495) * 0.05);
            day(open, Math.max(open, price) * (1 + random.nextDouble() * 0.01), Math.min(open, price) * (1 - random.nextDouble() * 0.01), price);
        }
    }

    /** "Verkaufsmuster in den Kerzen" as a reason would leave open which one it was. */
    @Test void aStrategyOnPatternsNamesTheOneItActedOn() {
        wander(420);
        StrategyTrial trial = trial(review(420, ReviewCosts.NONE), CatalogStrategyIds.CANDLE_PATTERNS);
        List<ReviewTrade> closed = trial.trades().stream().filter(trade -> !trade.open()).toList();
        assertTrue(closed.size() > 3, "purchases: " + closed.size());
        for (ReviewTrade trade : closed) {
            assertTrue(trade.buyReason().endsWith(" erkannt."), trade.buyReason());
            assertTrue(trade.sellReason().endsWith(" erkannt."), trade.sellReason());
        }
        assertTrue(closed.stream().map(ReviewTrade::sellReason).distinct().count() > 1);

        // On the evening of the signal the same reason stands beside "buy".
        ReviewTrade last = closed.get(closed.size() - 1);
        int day = bars.stream().map(Candle::time).toList().indexOf(last.signalAt());
        StrategyTrial then = trial(review(day + 1, ReviewCosts.NONE), CatalogStrategyIds.CANDLE_PATTERNS);
        assertEquals(StrategyTrial.State.BUY, then.state());
        assertEquals(last.buyReason(), then.reason());
        assertEquals("", trial(review(day + 2, ReviewCosts.NONE), CatalogStrategyIds.CANDLE_PATTERNS).reason(), "bought, no longer about to buy");
    }

    @Test void noLaterDayChangesWhatWasDecidedBefore() {
        wander(420);
        StrategyReview whole = review(420, HALF_PERCENT);
        int withTrades = 0;
        for (int cut : new int[] {200, 290, 351}) {
            StrategyReview then = review(cut, HALF_PERCENT);
            for (StrategyTrial trial : then.trials()) {
                List<ReviewTrade> closedThen = trial.trades().stream().filter(trade -> !trade.open()).toList();
                List<ReviewTrade> later = trial(whole, trial.strategy().id()).trades();
                assertEquals(closedThen, later.subList(0, closedThen.size()), trial.strategy().name() + " at day " + cut);
                if (trial.open().isPresent()) {
                    assertEquals(trial.open().get().boughtAt(), later.get(closedThen.size()).boughtAt(), trial.strategy().name());
                }
                withTrades += closedThen.isEmpty() ? 0 : 1;
            }
        }
        assertTrue(withTrades > 30, "the path gives most strategies something to do: " + withTrades);
        for (StrategyTrial trial : whole.trials()) {
            for (int i = 1; i < trial.trades().size(); i++) {
                assertFalse(trial.trades().get(i).boughtAt().isBefore(trial.trades().get(i - 1).soldAt()), "one purchase at a time");
            }
            double money = 1;
            for (ReviewTrade trade : trial.trades()) money *= 1 + trade.result() / 100;
            assertEquals((money - 1) * 100, trial.result(), 1e-6, trial.strategy().name());
            assertTrue(trial.setback() >= 0 && trial.setback() < 100);
        }
    }

    @Test void everyBuyingStrategyIsInTheReviewAndTheOneThatNeedsAnIdeaSaysSo() {
        riseAndFall();
        StrategyReview review = review(bars.size(), HALF_PERCENT);
        assertEquals(Scenario.ENGINE.catalog().stream().filter(definition -> definition.kind() == StrategyDefinition.Kind.ENTRY)
                .map(StrategyDefinition::id).toList(), review.trials().stream().map(trial -> trial.strategy().id()).toList());
        StrategyTrial rebound = trial(review, StrategyIds.S1_EVENT_REBOUND);
        assertEquals(StrategyTrial.State.NOT_CHECKED, rebound.state());
        assertFalse(rebound.checked());
        assertTrue(rebound.note().contains("Handelsplan"), rebound.note());

        // With a plan it is checked for today, and says that its past cannot be measured.
        TradePlan plan = StrategyFixtures.plan(bars.get(40).time());
        StrategyTrial withPlan = trial(review(bars.size(), HALF_PERCENT, START, Optional.of(plan)), StrategyIds.S1_EVENT_REBOUND);
        assertNotEquals(StrategyTrial.State.NOT_CHECKED, withPlan.state(), withPlan.note());
        assertFalse(withPlan.checked());
        assertTrue(withPlan.note().contains("frühere Jahre"), withPlan.note());
    }

    @Test void tooFewDaysAreSaidAndNothingIsMadeUp() {
        quiet(20, 100);
        StrategyReview few = review(20, HALF_PERCENT);
        assertTrue(few.complete());
        assertTrue(Finding.contains(few.findings(), Finding.Codes.HISTORY_TOO_SHORT));

        StrategyReview none = review(20, HALF_PERCENT, date(500), Optional.empty());
        assertFalse(none.complete());
        assertTrue(none.trials().stream().allMatch(trial -> trial.state() == StrategyTrial.State.NOT_CHECKED));
        assertTrue(Finding.contains(none.findings(), Finding.Codes.HISTORY_TOO_SHORT));
    }
}
