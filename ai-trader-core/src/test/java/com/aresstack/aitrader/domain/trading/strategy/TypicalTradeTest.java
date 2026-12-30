package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the purchases of a strategy usually went: measured on the winners, with the deepest price before the sale. */
class TypicalTradeTest {
    private static final Instant FIRST = Instant.parse("2025-01-02T08:00:00Z");

    private final List<Candle> bars = new ArrayList<>();
    private final List<ReviewTrade> trades = new ArrayList<>();

    /** Bought at 100, once down to the low, sold after so many days at the opening price. */
    private void purchase(int days, double low, double sold) {
        int bought = bars.size();
        for (int i = 0; i < days; i++) bar(100, 101, i == days / 2 ? low : 99.9, 100);
        // What happens on the last day after the sale is none of its business.
        bar(sold, sold + 1, 50, sold);
        trades.add(new ReviewTrade(at(bought).minusSeconds(60), at(bought), BigDecimal.valueOf(100), at(bought + days), BigDecimal.valueOf(sold), sold - 100, "", ""));
    }

    private void bar(double open, double high, double low, double close) {
        bars.add(new Candle(at(bars.size()), BigDecimal.valueOf(open), BigDecimal.valueOf(high), BigDecimal.valueOf(low), BigDecimal.valueOf(close), 1000));
    }

    private static Instant at(int bar) {
        return FIRST.plus(Duration.ofDays(bar));
    }

    private StrategyTrial trial() {
        StrategyDefinition strategy = new StrategyDefinition("demo", "Demo", StrategyDefinition.Kind.ENTRY, 1, "", "", "", List.of(), List.of(), List.of());
        return new StrategyTrial(strategy, new StrategySpec("demo", 1, Map.of(), AggregationPeriod.ONE_DAY, null), StrategyTrial.State.WAIT, null, null, "", "", "", trades,
                10, 5, 40, null);
    }

    @Test void theMiddleOfTheWinnersAndTheDipMostOfThemNeverPassed() {
        purchase(4, 98, 103);
        purchase(6, 97, 104);
        purchase(8, 96, 106);
        purchase(10, 95, 110);
        purchase(12, 80, 130);
        // A loser says how long a purchase lasts, but not what a good one looks like.
        purchase(3, 70, 72);

        TypicalTrade usual = TypicalTrade.of(trial(), bars).orElseThrow();
        assertEquals(5, usual.winners());
        assertEquals(6, usual.days(), "three, four, six, eight, ten and twelve days: the middle one");
        assertEquals(0.06, usual.rise(), 1e-9);
        assertEquals(0.05, usual.dip(), 1e-9, "four of five stayed above 95, the one down to 80 was the exception");
    }

    @Test void aHandfulOfWinnersIsNoHabit() {
        for (int i = 0; i < 4; i++) purchase(5, 98, 104);
        for (int i = 0; i < 9; i++) purchase(5, 90, 95);
        assertTrue(TypicalTrade.of(trial(), bars).isEmpty());
        purchase(5, 98, 104);
        assertTrue(TypicalTrade.of(trial(), bars).isPresent());
        assertTrue(TypicalTrade.of(trial(), List.of()).isEmpty(), "other prices than those it was checked with say nothing");
    }
}
