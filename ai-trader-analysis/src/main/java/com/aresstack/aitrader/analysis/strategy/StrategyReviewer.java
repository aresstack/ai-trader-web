package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.ReviewCosts;
import com.aresstack.aitrader.domain.trading.strategy.ReviewRequest;
import com.aresstack.aitrader.domain.trading.strategy.ReviewTrade;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Checks every buying strategy against the daily bars of one security, each in a single pass.
 *
 * <p>All are treated alike: a signal at the close of a day buys at the opening price of the next
 * one with everything there is, a reason to sell at a close sells at the next opening price, and
 * nothing is bought while something is held. A chart strategy sells on its own counter signal. The
 * others name no exit of their own; they sell with the trailing stop of the catalogue, and at their
 * target where the signal states one. Nothing here looks at a bar after the decision it makes.
 */
final class StrategyReviewer {
    /** Fewer trading days than this say nothing about a strategy. */
    static final int FEWEST_DAYS = 60;
    /**
     * Trading days the rules get before the first purchase counts, as far as there are that many:
     * holding must not start months before the strategies can say anything.
     */
    static final int WARM_UP = 60;

    private final StrategyEngine engine;
    private final IndicatorEngine indicators;

    StrategyReviewer(StrategyEngine engine, IndicatorEngine indicators) {
        this.engine = engine;
        this.indicators = indicators;
    }

    /** The bars as arrays, and which of them the check may trade on. */
    private static final class Market {
        final BarSeries series;
        final List<Candle> bars;
        final int n;
        final int first;
        final double[] open;
        final double[] high;
        final double[] close;
        final Map<Instant, Integer> byClose = new HashMap<>();
        final Instant asOf;
        final TradingCalendar calendar;
        final ReviewCosts costs;

        Market(ReviewRequest request) {
            BarSeries given = request.daily();
            calendar = request.calendar() != null ? request.calendar() : TradingCalendar.weekdays(given.zone(), LocalTime.MIN, LocalTime.MAX, null);
            costs = request.costs();
            List<Candle> closed = given.closedCandles().stream().filter(candle -> candle.close() != null && candle.close().signum() > 0).toList();
            // A day that is over counts at once, and prices of yesterday are good enough to look back with.
            Instant end = closed.isEmpty() ? request.asOf() : closed.get(closed.size() - 1).time().plus(BarSeries.nominal(given.period()));
            asOf = end.isAfter(request.asOf()) ? end : request.asOf();
            series = BarSeries.ofClosed(given.listing(), given.period(), given.zone(), closed, given.source(),
                    given.quality().fresh() ? given.quality() : DataQuality.DELAYED, given.loadedAt());
            bars = closed;
            n = bars.size();
            open = new double[n];
            high = new double[n];
            close = new double[n];
            Instant[] closes = Run.closeTimes(bars, series);
            int from = n;
            for (int i = 0; i < n; i++) {
                Candle bar = bars.get(i);
                close[i] = bar.close().doubleValue();
                open[i] = bar.open() == null || bar.open().signum() <= 0 ? close[i] : bar.open().doubleValue();
                high[i] = bar.high() == null ? Math.max(open[i], close[i]) : bar.high().doubleValue();
                byClose.put(closes[i], i);
                if (from == n && !day(i).isBefore(request.from())) from = i;
            }
            first = Math.max(from, Math.max(0, Math.min(WARM_UP, n - FEWEST_DAYS)));
        }

        LocalDate day(int i) {
            return calendar.dayOf(bars.get(i).time());
        }

        Instant at(int i) {
            return bars.get(i).time();
        }
    }

    /**
     * How a purchase ends: marks of the rule itself, or a stop that follows the highest close, and a target.
     *
     * @param reason why it is sold; {@code null} when the marks say it themselves
     * @param rule   the same as a sentence for all of its sales
     */
    private record Exit(StrategySignal[] marks, double[] trail, String reason, String rule) {
        String because(int bar) {
            return reason != null ? reason : why(marks[bar]);
        }
    }

    private static String why(StrategySignal signal) {
        return String.join(" ", signal.explanation());
    }

    StrategyReview review(ReviewRequest request) {
        List<StrategyDefinition> strategies = engine.catalog().stream().filter(definition -> definition.kind() == StrategyDefinition.Kind.ENTRY).toList();
        if (request.daily().period() != AggregationPeriod.ONE_DAY) throw new IllegalArgumentException("The check needs daily bars.");
        Market market = new Market(request);
        int days = market.n - market.first;
        if (days < 2) {
            Finding reason = Finding.blocking(Finding.Codes.HISTORY_TOO_SHORT, "Zu diesem Wert gibt es keine Tageskurse aus dem gewählten Zeitraum.");
            return StrategyReview.none(strategies.stream().map(definition -> StrategyTrial.notChecked(definition, spec(request, definition), reason.message())).toList(), reason);
        }
        List<Finding> findings = new ArrayList<>();
        if (days < FEWEST_DAYS) {
            findings.add(Finding.warning(Finding.Codes.HISTORY_TOO_SHORT, "Es gibt erst " + days + " Handelstage mit Kursen. Das ist zu wenig, um eine Strategie zu beurteilen."));
        }
        double[] hold = new double[days];
        for (int i = 0; i < days; i++) hold[i] = 1 + market.costs.result(market.open[market.first], market.close[market.first + i]) / 100;
        List<StrategyTrial> trials = new ArrayList<>();
        for (StrategyDefinition definition : strategies) trials.add(trial(request, market, hold, definition));
        return new StrategyReview(market.day(market.first), market.day(market.n - 1), (hold[days - 1] - 1) * 100, setback(hold), market.costs, trials,
                sells(request, market), findings);
    }

    /** The counter signals within the period, by the strategy that sells on them and with its own settings. */
    private Map<String, List<StrategySignal>> sells(ReviewRequest request, Market market) {
        Map<String, List<StrategySignal>> sells = new HashMap<>();
        Instant from = market.at(market.first);
        for (String entry : CatalogStrategyIds.entries()) {
            String exit = CatalogStrategyIds.exitOf(entry);
            StrategySpec settings = spec(request, engine.definition(exit).orElseThrow());
            StrategySpec rule = new StrategySpec(entry, engine.defaults(entry).orElseThrow().ruleVersion(), settings.parameters(), AggregationPeriod.ONE_DAY, settings.priceKind());
            sells.put(exit, StrategyScan.sells(engine, rule, context(market, Optional.empty())).signals().stream()
                    .filter(signal -> !signal.confirmedAt().isBefore(from)).toList());
        }
        return sells;
    }

    private StrategySpec spec(ReviewRequest request, StrategyDefinition definition) {
        StrategySpec changed = request.specs().get(definition.id());
        StrategySpec spec = changed != null ? changed : engine.defaults(definition.id()).orElseThrow();
        return new StrategySpec(spec.strategyId(), spec.ruleVersion(), spec.parameters(), AggregationPeriod.ONE_DAY, spec.priceKind());
    }

    private StrategyTrial trial(ReviewRequest request, Market market, double[] hold, StrategyDefinition definition) {
        StrategySpec spec = spec(request, definition);
        if (definition.id().equals(StrategyIds.S1_EVENT_REBOUND)) return withPlan(request, market, definition, spec);
        StrategyContext context = context(market, Optional.empty());
        StrategyEvaluation buys = StrategyScan.all(engine, spec, context);
        Optional<Finding> blocked = buys.findings().stream().filter(Finding::blocks).findFirst();
        if (blocked.isPresent()) return StrategyTrial.notChecked(definition, spec, blocked.get().message());
        return simulate(market, hold, definition, spec, marks(market, buys.signals()), exit(request, market, definition, spec, context));
    }

    private static StrategyContext context(Market market, Optional<TradePlan> plan) {
        return new StrategyContext(market.series, Optional.of(market.series), plan, Optional.empty(), List.of(), market.calendar, market.asOf);
    }

    /** The rebound after a news item needs the item: it is checked for today with a plan, and never against the past. */
    private StrategyTrial withPlan(ReviewRequest request, Market market, StrategyDefinition definition, StrategySpec spec) {
        if (request.plan().isEmpty()) {
            return StrategyTrial.notChecked(definition, spec, "Dafür braucht es einen Handelsplan mit einer Idee zu diesem Wert.");
        }
        StrategyEvaluation now = engine.evaluate(spec, context(market, request.plan()));
        Optional<Finding> blocked = now.findings().stream().filter(Finding::blocks).findFirst();
        if (blocked.isPresent()) return StrategyTrial.notChecked(definition, spec, blocked.get().message());
        String past = "Geprüft mit der Idee aus dem Handelsplan. Für frühere Jahre gibt es keine Nachrichten, an denen man sie messen könnte.";
        Optional<StrategySignal> signal = now.signals().stream().filter(found -> found.type() == StrategySignal.Type.ENTRY).findFirst();
        if (signal.isPresent()) {
            int bar = market.byClose.getOrDefault(signal.get().confirmedAt(), market.n - 1);
            return new StrategyTrial(definition, spec, StrategyTrial.State.BUY, market.at(bar), signal.get().referencePrice(), why(signal.get()), past, "",
                    List.of(), 0, 0, 0, null);
        }
        boolean watching = now.observations().stream().anyMatch(observation -> observation.state() == Observation.State.WATCHING);
        return new StrategyTrial(definition, spec, StrategyTrial.State.WAIT, null, null, "",
                watching ? "Der Kurs ist weit genug gefallen, eine Erholung steht noch aus. " + past : past, "", List.of(), 0, 0, 0, null);
    }

    private static StrategySignal[] marks(Market market, List<StrategySignal> signals) {
        StrategySignal[] marks = new StrategySignal[market.n];
        for (StrategySignal signal : signals) {
            Integer bar = market.byClose.get(signal.confirmedAt());
            if (bar != null) marks[bar] = signal;
        }
        return marks;
    }

    private Exit exit(ReviewRequest request, Market market, StrategyDefinition definition, StrategySpec spec, StrategyContext context) {
        if (CatalogStrategyIds.entries().contains(definition.id())) {
            String counter = StrategyNames.of(CatalogStrategyIds.exitOf(definition.id())).name();
            // The name of a rule says why it sold; of one that goes by patterns the reader wants to know which.
            return new Exit(marks(market, StrategyScan.sells(engine, spec, context).signals()), null, CatalogStrategyIds.onPatterns(definition.id()) ? null : counter,
                    "Verkauft wird beim Gegensignal „" + counter + "“.");
        }
        StrategyDefinition stop = engine.definition(StrategyIds.E4_ATR_TRAIL).orElseThrow();
        StrategySpec settings = request.specs().getOrDefault(stop.id(), engine.defaults(stop.id()).orElseThrow());
        double period = value(settings, stop, "atrPeriod");
        double multiple = value(settings, stop, "atrMultiple");
        double[] distance = new double[market.n];
        Arrays.fill(distance, Double.NaN);
        if (market.n > period) {
            double[] atr = indicators.compute(new IndicatorSpec(IndicatorType.ATR, Map.of("period", period)), market.bars).line("value").orElseThrow().values();
            for (int i = 0; i < market.n; i++) distance[i] = multiple * atr[i];
        }
        boolean target = definition.id().equals(StrategyIds.S3_BAND_REVERSION);
        return new Exit(new StrategySignal[market.n], distance, stop.name(),
                (target ? "Verkauft wird, sobald der Kurs die Mitte seiner Spanne erreicht, sonst" : "Verkauft wird") + " mit einem mitwandernden Stopp.");
    }

    private static double value(StrategySpec spec, StrategyDefinition definition, String key) {
        BigDecimal given = spec.parameters().get(key);
        return given != null ? given.doubleValue() : definition.parameters().stream().filter(parameter -> parameter.key().equals(key))
                .findFirst().orElseThrow().defaultValue().doubleValue();
    }

    private StrategyTrial simulate(Market market, double[] hold, StrategyDefinition definition, StrategySpec spec, StrategySignal[] buys, Exit exit) {
        List<ReviewTrade> trades = new ArrayList<>();
        double[] worth = new double[market.n - market.first];
        double money = 1;
        int bought = -1;
        int held = 0;
        double target = Double.NaN;
        double highest = Double.NaN;
        double level = Double.NaN;
        String sell = null;
        for (int i = market.first; i < market.n; i++) {
            boolean sold = false;
            if (bought >= 0 && sell != null) {
                trades.add(trade(market, buys, bought, i, market.open[i], sell));
                money *= 1 + trades.get(trades.size() - 1).result() / 100;
                bought = -1;
                sold = true;
            }
            if (bought < 0 && !sold && i > 0 && buys[i - 1] != null) {
                bought = i;
                highest = Double.NEGATIVE_INFINITY;
                level = Double.NaN;
                BigDecimal aim = buys[i - 1].target();
                target = aim != null && aim.doubleValue() > market.open[i] ? aim.doubleValue() : Double.NaN;
            }
            sell = null;
            if (bought >= 0) {
                held++;
                if (!Double.isNaN(target) && market.high[i] >= target) {
                    trades.add(trade(market, buys, bought, i, Math.max(target, market.open[i]), "Ziel erreicht"));
                    money *= 1 + trades.get(trades.size() - 1).result() / 100;
                    bought = -1;
                } else {
                    if (exit.marks()[i] != null) sell = exit.because(i);
                    if (exit.trail() != null) {
                        if (!Double.isNaN(level) && market.close[i] < level) sell = exit.reason();
                        highest = Math.max(highest, market.close[i]);
                        double next = highest - exit.trail()[i];
                        if (!Double.isNaN(next) && (Double.isNaN(level) || next > level)) level = next;
                    }
                }
            }
            worth[i - market.first] = bought < 0 ? money : money * (1 + market.costs.result(market.open[bought], market.close[i]) / 100);
        }
        int last = market.n - 1;
        StrategyTrial.State state = StrategyTrial.State.WAIT;
        Instant since = null;
        BigDecimal price = null;
        String reason = "";
        if (bought >= 0) {
            state = sell != null ? StrategyTrial.State.SELL : StrategyTrial.State.HOLD;
            since = market.at(sell != null ? last : bought);
            price = Run.decimal(sell != null ? market.close[last] : market.open[bought]);
            trades.add(trade(market, buys, bought, -1, market.close[last], ""));
        } else if (buys[last] != null) {
            state = StrategyTrial.State.BUY;
            since = market.at(last);
            price = Run.decimal(market.close[last]);
            reason = why(buys[last]);
        }
        return new StrategyTrial(definition, spec, state, since, price, reason, "", exit.rule(), trades, (worth[worth.length - 1] - 1) * 100,
                setback(worth), 100.0 * held / worth.length, halves(worth, hold));
    }

    /** How far the money put into the strategy got ahead of the held one in each half of the period, in percentage points. */
    private static StrategyTrial.Halves halves(double[] worth, double[] hold) {
        int middle = worth.length / 2, last = worth.length - 1;
        return new StrategyTrial.Halves((worth[middle] - hold[middle]) * 100, (worth[last] / worth[middle] - hold[last] / hold[middle]) * 100);
    }

    /** @param sold bar of the sale, -1 while the purchase is open */
    private static ReviewTrade trade(Market market, StrategySignal[] buys, int bought, int sold, double price, String reason) {
        StrategySignal signal = buys[bought - 1];
        return new ReviewTrade(market.at(bought - 1), market.at(bought), Run.decimal(market.open[bought]), sold < 0 ? null : market.at(sold), Run.decimal(price),
                market.costs.result(market.open[bought], price), why(signal), reason);
    }

    /** Largest fall from a high, in percent, as a positive number. */
    private static double setback(double[] worth) {
        double top = 1;
        double deepest = 0;
        for (double value : worth) {
            top = Math.max(top, value);
            deepest = Math.max(deepest, 1 - value / top);
        }
        return deepest * 100;
    }
}
