package com.aresstack.aitrader.adapter.demo.trading.strategy;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.data.Bar;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Synthetic price paths for the strategy rules, one per situation, each small enough to check by
 * hand. All of them start at {@link #START}, a Monday morning inside the demo session; rows are
 * open, high, low, close.
 */
public final class StrategyFixtures {
    /** 09:00 in the demo time zone on Monday 2026-03-02. */
    public static final Instant START = Instant.parse("2026-03-02T08:00:00Z");
    public static final AggregationPeriod INTERVAL = AggregationPeriod.FIFTEEN_MINUTES;
    public static final PlanId PLAN = new PlanId("DEMO-PLAN-1");

    private StrategyFixtures() {
    }

    public static BarSeries series(String[][] rows) {
        return TradingFixtures.series(TradingFixtures.UNDERLYING_LISTING, INTERVAL, TradingFixtures.candles(START, INTERVAL, rows));
    }

    /** Close of bar {@code index} of a series starting at {@link #START}. */
    public static Instant closeOf(int index) {
        return START.plus(BarSeries.nominal(INTERVAL).multipliedBy(index + 1L));
    }

    public static String[] row(String open, String high, String low, String close) {
        return new String[] {open, high, low, close};
    }

    private static String[][] repeat(int count, String[] row) {
        String[][] rows = new String[count][];
        for (int i = 0; i < count; i++) rows[i] = row;
        return rows;
    }

    // ── Plans ───────────────────────────────────────────────────

    /** A demo plan with the demo thesis, written at {@code createdAt}. */
    public static TradePlan plan(Instant createdAt) {
        return plan(createdAt, TradingFixtures.thesis(), null, List.of());
    }

    public static TradePlan plan(Instant createdAt, Thesis thesis, StrategySpec entry, List<StrategySpec> exits) {
        PlanVersion first = new PlanVersion(1, createdAt, "Plan eröffnet", thesis, ThesisState.ACTIVE, "", Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.ofNullable(entry), exits, null, TradingContracts.VERSION);
        return new TradePlan(PLAN, Optional.of(TradingFixtures.UNDERLYING_ID), TradingFixtures.UNDERLYING, TradingMode.DEMO,
                TradePlan.OpenedFrom.CHART, List.of(first));
    }

    /** The same plan with one more version in the given state, e.g. a refutation. */
    public static TradePlan withState(TradePlan plan, ThesisState state, Instant at, String reason) {
        PlanVersion current = plan.current();
        return plan.with(new PlanVersion(current.number() + 1, at, reason, current.thesis(), state, current.chartDeviation(),
                current.product(), current.productTerms(), current.profile(), current.entry(), current.exits(), current.limits(),
                TradingContracts.VERSION));
    }

    // ── S1: event rebound ───────────────────────────────────────

    /** The thesis of {@link #rebound()} is written at the close of the twentieth bar. */
    public static Instant reboundThesisAt() {
        return closeOf(19);
    }

    /**
     * Twenty bars with a high of 100, a fall to a close of 97 (high 98), then a bar that opens at
     * 97 and closes at 99: above the previous high and above its own open.
     */
    public static String[][] rebound() {
        return TradingFixtures.concat(repeat(20, row("99.5", "100", "99", "99.5")),
                new String[][] {row("98", "98", "96.8", "97"), row("97", "99.2", "96.9", "99")});
    }

    /** As {@link #rebound()}, but the bar after the fall stays below the previous high. */
    public static String[][] reboundWithoutRecovery() {
        return TradingFixtures.concat(repeat(20, row("99.5", "100", "99", "99.5")),
                new String[][] {row("98", "98", "96.8", "97"), row("97", "97.9", "96.5", "97.6")});
    }

    // ── S2: pullback in an uptrend ──────────────────────────────

    /** Sixty finished daily bars ending the day before {@link #START}, closes rising or falling by 0.5 a day. */
    public static BarSeries dailyTrend(boolean rising) {
        return dailyTrend(rising, null);
    }

    /** The same with today's unfinished daily bar on top, closing at {@code unfinishedClose} so far. */
    public static BarSeries dailyTrend(boolean rising, String unfinishedClose) {
        Instant today = Instant.parse("2026-03-02T00:00:00Z");
        List<Bar> bars = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            double close = rising ? 100 + i * 0.5 : 160 - i * 0.5;
            bars.add(Bar.closed(new Candle(today.minus(Duration.ofDays(60L - i)), TradingFixtures.n(String.valueOf(close - 0.2)),
                    TradingFixtures.n(String.valueOf(close + 0.3)), TradingFixtures.n(String.valueOf(close - 0.4)),
                    TradingFixtures.n(String.valueOf(close)), 1000L)));
        }
        if (unfinishedClose != null) {
            bars.add(new Bar(new Candle(today, TradingFixtures.n("130"), TradingFixtures.n(unfinishedClose).max(TradingFixtures.n("130")),
                    TradingFixtures.n(unfinishedClose).min(TradingFixtures.n("130")), TradingFixtures.n(unfinishedClose), 1000L), false, 0));
        }
        return new BarSeries(TradingFixtures.UNDERLYING_LISTING, AggregationPeriod.ONE_DAY, TradingFixtures.ZONE, bars,
                TradingFixtures.SOURCE, DataQuality.FIXTURE, TradingFixtures.NOW, false);
    }

    /**
     * Sixteen bars creeping up with a range of 1 each, a fall of about two ranges below the
     * session high, then a bar closing above the previous high and its own open.
     */
    public static String[][] pullback(boolean recovers) {
        String[][] rise = new String[16][];
        for (int i = 0; i < rise.length; i++) {
            double base = 130 + i * 0.2;
            rise[i] = row(String.valueOf(base), String.valueOf(base + 0.6), String.valueOf(base - 0.4), String.valueOf(base + 0.2));
        }
        String[] last = recovers ? row("131.6", "133", "131.5", "132.9") : row("131.5", "132", "131", "131.2");
        return TradingFixtures.concat(rise, new String[][] {row("132.5", "132.6", "131.4", "131.5"), last});
    }

    // ── S3: back into the band ──────────────────────────────────

    /** Twenty bars swinging between 99.5 and 100.5, a close at 97 below the lower band, then a close at 98.9 back inside. */
    public static String[][] bandReversion() {
        return TradingFixtures.concat(swinging(20), new String[][] {row("99.5", "99.6", "96.8", "97"), row("97", "99", "96.9", "98.9")});
    }

    /** Bars alternating between closes of 100.5 and 99.5. */
    public static String[][] swinging(int count) {
        String[][] rows = new String[count][];
        for (int i = 0; i < count; i++) {
            rows[i] = i % 2 == 0 ? row("99.5", "100.6", "99.4", "100.5") : row("100.5", "100.6", "99.4", "99.5");
        }
        return rows;
    }

    // ── S4: breakout and retest ─────────────────────────────────

    /**
     * Sixteen quiet bars, a swing high at 100 confirmed two bars later, a close at 100.8 above
     * it. With a retest the next bar dips to 100.1 and closes at 100.6; without one the price
     * runs away and never comes back to the level.
     */
    public static String[][] breakout(boolean retest) {
        String[][] start = TradingFixtures.concat(repeat(16, row("99", "99.5", "98.5", "99")), new String[][] {
                row("99", "99.6", "98.8", "99.4"), row("99.4", "100", "99", "99.5"), row("99.5", "99.7", "98.7", "99"),
                row("99", "99.4", "98.5", "98.9"), row("98.9", "99.5", "98.6", "99.3"), row("99.3", "100.9", "99.2", "100.8")});
        String[][] after = retest
                ? new String[][] {row("100.8", "101", "100.1", "100.6")}
                : new String[][] {row("100.8", "101.5", "100.6", "101.2"), row("101.2", "101.9", "101", "101.6"),
                row("101.6", "102.3", "101.4", "102"), row("102", "102.7", "101.8", "102.4"), row("102.4", "103.1", "102.2", "102.8"),
                row("102.8", "103.5", "102.6", "103.2")};
        return TradingFixtures.concat(start, after);
    }

    /** The plan of the breakout paths is written at the close of the twentieth bar, before the breakout. */
    public static Instant breakoutThesisAt() {
        return closeOf(19);
    }

    // ── E2 and E3: second failed breakout ───────────────────────

    /** Index of the bar that confirms the second high in {@link #doubleTop()}. */
    public static final int DOUBLE_TOP_CONFIRMED = 25;
    /** Index of the bar that closes below the neckline in {@link #doubleTop()}. */
    public static final int NECKLINE_BROKEN = 27;

    /**
     * Highs at 100 and 100.20 with a low of 98 between them and a range of about 1 per bar. The
     * second high is confirmed by its second bar to the right; two bars later the close of 97.90
     * breaks the neckline.
     */
    public static String[][] doubleTop() {
        return TradingFixtures.concat(doubleTopUntilSecondHigh(), new String[][] {row("99.8", "100.2", "99.5", "99.7"),
                row("99.7", "99.9", "99.2", "99.4"), row("99.4", "99.6", "98.9", "99"), row("99", "99.2", "98.4", "98.6"),
                row("98.6", "98.7", "97.8", "97.9")});
    }

    /** The same start, but the second attempt closes at 101.3, clearly above the first high: a breakout. */
    public static String[][] doubleTopBrokenOut() {
        return TradingFixtures.concat(doubleTopUntilSecondHigh(), new String[][] {row("99.8", "101.5", "99.7", "101.3"),
                row("101.3", "101.4", "100.6", "100.9"), row("100.9", "101", "100.4", "100.7"), row("100.7", "100.9", "100.2", "100.5")});
    }

    private static String[][] doubleTopUntilSecondHigh() {
        return TradingFixtures.concat(repeat(15, row("97", "97.5", "96.5", "97")), new String[][] {
                row("97", "98.5", "96.9", "98.3"), row("98.3", "99.4", "98.2", "99.2"), row("99.2", "100", "99", "99.6"),
                row("99.6", "99.7", "98.9", "99.1"), row("99.1", "99.3", "98.3", "98.5"), row("98.5", "98.9", "98", "98.4"),
                row("98.4", "99.2", "98.3", "99.1"), row("99.1", "99.9", "99", "99.8")});
    }
}
