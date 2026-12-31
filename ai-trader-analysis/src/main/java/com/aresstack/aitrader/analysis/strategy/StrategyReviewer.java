package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.ReviewRequest;
import com.aresstack.aitrader.domain.trading.strategy.ReviewTrade;
import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import com.aresstack.aitrader.domain.trading.strategy.TryOut;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * Checks every buying strategy against the daily bars of one security, each in a single pass.
 *
 * <p>All are treated alike, see {@link PastPurchases}. A chart strategy sells on its own counter signal. The
 * others name no exit of their own; they sell with the trailing stop of the catalogue, and at their
 * target where the signal states one. The user's own stop, target and holding time come on top or take the
 * place of that, see {@link SellRules}.
 */
final class StrategyReviewer {
    static final int FEWEST_DAYS = PastMarket.FEWEST_DAYS;
    static final int WARM_UP = PastMarket.WARM_UP;

    private final StrategyEngine engine;
    private final IndicatorEngine indicators;

    StrategyReviewer(StrategyEngine engine, IndicatorEngine indicators) {
        this.engine = engine;
        this.indicators = indicators;
    }

    StrategyReview review(ReviewRequest request) {
        return review(request, engine.catalog().stream().filter(definition -> definition.kind() == StrategyDefinition.Kind.ENTRY).toList());
    }

    private StrategyReview review(ReviewRequest request, List<StrategyDefinition> strategies) {
        PastMarket market = market(request);
        if (market.days() < 2) {
            Finding reason = Finding.blocking(Finding.Codes.HISTORY_TOO_SHORT, "Zu diesem Wert gibt es keine Tageskurse aus dem gewählten Zeitraum.");
            return StrategyReview.none(strategies.stream().map(definition -> StrategyTrial.notChecked(definition, spec(request, definition), reason.message())).toList(), reason);
        }
        double[] hold = market.hold();
        List<StrategyTrial> trials = new ArrayList<>();
        for (StrategyDefinition definition : strategies) trials.add(trial(request, market, hold, definition));
        return review(market, hold, trials, sells(request, market));
    }

    private static StrategyReview review(PastMarket market, double[] hold, List<StrategyTrial> trials, Map<String, List<StrategySignal>> sells) {
        List<Finding> findings = new ArrayList<>();
        if (market.days() < FEWEST_DAYS) {
            findings.add(Finding.warning(Finding.Codes.HISTORY_TOO_SHORT, "Es gibt erst " + market.days()
                    + " Handelstage mit Kursen. Das ist zu wenig, um eine Strategie zu beurteilen."));
        }
        return new StrategyReview(market.day(market.first), market.day(market.n - 1), (hold[hold.length - 1] - 1) * 100, PastPurchases.setback(hold, false),
                market.costs, trials, sells, findings);
    }

    /** One strategy closely, with every limit the user could set instead of the ones in the request. */
    TryOut tryOut(ReviewRequest request, String strategyId) {
        StrategyDefinition definition = engine.definition(strategyId).filter(found -> found.kind() == StrategyDefinition.Kind.ENTRY)
                .orElseThrow(() -> new IllegalArgumentException("No buying strategy: " + strategyId));
        PastMarket market = market(request);
        if (market.days() < 2 || strategyId.equals(StrategyIds.S1_EVENT_REBOUND)) return TryOut.none(review(request, List.of(definition)), request.rules());
        double[] hold = market.hold();
        StrategySpec spec = spec(request, definition);
        StrategyContext context = context(market, Optional.empty());
        StrategyEvaluation buys = StrategyScan.all(engine, spec, context);
        Optional<Finding> blocked = buys.findings().stream().filter(Finding::blocks).findFirst();
        if (blocked.isPresent()) {
            return TryOut.none(review(market, hold, List.of(StrategyTrial.notChecked(definition, spec, blocked.get().message())), Map.of()), request.rules());
        }
        StrategySignal[] marks = marks(market, buys.signals());
        PastPurchases purchases = new PastPurchases(market, marks, ownWay(request, market, definition, spec, context));
        PastPurchases.Course course = course(purchases, request, request.rules());
        StrategyTrial bought = trial(request, market, hold, definition, spec, marks, course, purchases);
        StrategyTrial share = request.warrant().isEmpty() ? bought : trial(request, market, hold, definition, spec, marks, purchases.shares(request.rules()), purchases);
        StrategyReview review = review(market, hold, List.of(bought), Map.of());
        List<TryOut.Variation> variations = new ArrayList<>();
        for (SellRules.Limit limit : SellRules.Limit.values()) {
            for (double value : request.rules().choices(limit)) {
                PastPurchases.Course other = value == request.rules().value(limit) ? course : course(purchases, request, request.rules().with(limit, value));
                variations.add(new TryOut.Variation(limit, value, other.result(), other.closed(), other.won(), value == 0 ? 0 : ended(other, limit, request.rules())));
            }
        }
        List<LocalDate> days = IntStream.range(market.first, market.n).mapToObj(market::day).toList();
        return new TryOut(review, request.rules(), request.warrant().orElse(request.costs()), days, percent(course.worth()), percent(hold), variations, course.term(), share);
    }

    private static int ended(PastPurchases.Course course, SellRules.Limit limit, SellRules rules) {
        return switch (limit) {
            case STOP -> course.ended(PastPurchases.STOPPED);
            case TARGET -> course.ended(PastPurchases.TARGET);
            case DAYS -> course.ended(PastPurchases.TIME);
            // Without a target of the user the one that was reached is the strategy's.
            case OWN_WAY -> course.closed() - course.ended(PastPurchases.STOPPED) - (rules.target() == 0 ? 0 : course.ended(PastPurchases.TARGET))
                    - course.ended(PastPurchases.TIME) - course.ended(PastPurchases.TERM);
        };
    }

    private static List<Double> percent(double[] worth) {
        return Arrays.stream(worth).mapToObj(value -> (value - 1) * 100).toList();
    }

    private static PastMarket market(ReviewRequest request) {
        if (request.daily().period() != AggregationPeriod.ONE_DAY) throw new IllegalArgumentException("The check needs daily bars.");
        return new PastMarket(request);
    }

    private static PastPurchases.Course course(PastPurchases purchases, ReviewRequest request, SellRules rules) {
        return request.warrant().map(fees -> purchases.warrants(rules, fees)).orElseGet(() -> purchases.shares(rules));
    }

    /** The counter signals within the period, by the strategy that sells on them and with its own settings. */
    private Map<String, List<StrategySignal>> sells(ReviewRequest request, PastMarket market) {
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

    private StrategyTrial trial(ReviewRequest request, PastMarket market, double[] hold, StrategyDefinition definition) {
        StrategySpec spec = spec(request, definition);
        if (definition.id().equals(StrategyIds.S1_EVENT_REBOUND)) return withPlan(request, market, definition, spec);
        StrategyContext context = context(market, Optional.empty());
        StrategyEvaluation buys = StrategyScan.all(engine, spec, context);
        Optional<Finding> blocked = buys.findings().stream().filter(Finding::blocks).findFirst();
        if (blocked.isPresent()) return StrategyTrial.notChecked(definition, spec, blocked.get().message());
        StrategySignal[] marks = marks(market, buys.signals());
        PastPurchases purchases = new PastPurchases(market, marks, ownWay(request, market, definition, spec, context));
        return trial(request, market, hold, definition, spec, marks, course(purchases, request, request.rules()), purchases);
    }

    private static StrategyContext context(PastMarket market, Optional<TradePlan> plan) {
        return new StrategyContext(market.series, Optional.of(market.series), plan, Optional.empty(), List.of(), market.calendar, market.asOf);
    }

    /** The rebound after a news item needs the item: it is checked for today with a plan, and never against the past. */
    private StrategyTrial withPlan(ReviewRequest request, PastMarket market, StrategyDefinition definition, StrategySpec spec) {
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
            return new StrategyTrial(definition, spec, StrategyTrial.State.BUY, market.at(bar), signal.get().referencePrice(), PastPurchases.why(signal.get()), past, "",
                    List.of(), 0, 0, 0, null);
        }
        boolean watching = now.observations().stream().anyMatch(observation -> observation.state() == Observation.State.WATCHING);
        return new StrategyTrial(definition, spec, StrategyTrial.State.WAIT, null, null, "",
                watching ? "Der Kurs ist weit genug gefallen, eine Erholung steht noch aus. " + past : past, "", List.of(), 0, 0, 0, null);
    }

    private static StrategySignal[] marks(PastMarket market, List<StrategySignal> signals) {
        StrategySignal[] marks = new StrategySignal[market.n];
        for (StrategySignal signal : signals) {
            Integer bar = market.byClose.get(signal.confirmedAt());
            if (bar != null) marks[bar] = signal;
        }
        return marks;
    }

    private PastPurchases.OwnWay ownWay(ReviewRequest request, PastMarket market, StrategyDefinition definition, StrategySpec spec, StrategyContext context) {
        if (CatalogStrategyIds.entries().contains(definition.id())) {
            String counter = StrategyNames.of(CatalogStrategyIds.exitOf(definition.id())).name();
            // The name of a rule says why it sold; of one that goes by patterns the reader wants to know which.
            return new PastPurchases.OwnWay(marks(market, StrategyScan.sells(engine, spec, context).signals()), null,
                    CatalogStrategyIds.onPatterns(definition.id()) ? null : counter, List.of("beim Gegensignal „" + counter + "“"));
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
        return new PastPurchases.OwnWay(new StrategySignal[market.n], distance, stop.name(),
                target ? List.of("in der Mitte seiner üblichen Spanne", "mit einem mitwandernden Stopp") : List.of("mit einem mitwandernden Stopp"));
    }

    private static double value(StrategySpec spec, StrategyDefinition definition, String key) {
        BigDecimal given = spec.parameters().get(key);
        return given != null ? given.doubleValue() : definition.parameters().stream().filter(parameter -> parameter.key().equals(key))
                .findFirst().orElseThrow().defaultValue().doubleValue();
    }

    private static StrategyTrial trial(ReviewRequest request, PastMarket market, double[] hold, StrategyDefinition definition, StrategySpec spec, StrategySignal[] buys,
                                       PastPurchases.Course course, PastPurchases purchases) {
        int last = market.n - 1;
        StrategyTrial.State state = StrategyTrial.State.WAIT;
        Instant since = null;
        BigDecimal price = null;
        String reason = "";
        ReviewTrade newest = course.trades().isEmpty() ? null : course.trades().get(course.trades().size() - 1);
        if (newest != null && newest.open()) {
            boolean sells = course.sell() != null;
            state = sells ? StrategyTrial.State.SELL : StrategyTrial.State.HOLD;
            since = sells ? market.at(last) : newest.boughtAt();
            price = sells ? Run.decimal(market.close[last]) : newest.buyPrice();
        } else if (buys[last] != null) {
            state = StrategyTrial.State.BUY;
            since = market.at(last);
            price = Run.decimal(market.close[last]);
            reason = PastPurchases.why(buys[last]);
        }
        return new StrategyTrial(definition, spec, state, since, price, reason, "", purchases.rule(request.rules(), course.term() > 0), course.trades(), course.result(),
                course.setback(), course.invested(), halves(course, hold));
    }

    /** How far the money put into the strategy got ahead of the held one in each half of the period, in percentage points. */
    private static StrategyTrial.Halves halves(PastPurchases.Course course, double[] hold) {
        double[] worth = course.worth();
        int middle = worth.length / 2, last = worth.length - 1;
        double second = course.sameStake() ? worth[last] - worth[middle] : worth[last] / worth[middle] - 1;
        return new StrategyTrial.Halves((worth[middle] - hold[middle]) * 100, (second - (hold[last] / hold[middle] - 1)) * 100);
    }
}
