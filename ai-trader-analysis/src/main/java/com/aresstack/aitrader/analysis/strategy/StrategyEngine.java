package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.DoubleTops;
import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.SwingPoints;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.strategy.CoverageRow;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.PatternMatch;
import com.aresstack.aitrader.domain.trading.strategy.ReviewRequest;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;
import com.aresstack.aitrader.domain.trading.strategy.StrategyReview;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.TryOut;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The strategy catalogue and its deterministic evaluation. An evaluation recomputes the rule
 * over the finished bars known at {@code asOf}; because every rule decides bar by bar from the
 * past only, earlier observations keep their ids and outcomes whatever arrives later. A signal is
 * handed out once: observations the caller already knows as confirmed yield none again.
 */
public final class StrategyEngine implements StrategyAnalysis {
    private static final Set<String> INTERNAL_KEYS = Set.of("variant", "event", Run.COUNTER, Run.DIRECTION, PatternSignals.TOLERANCES);
    private static final Set<String> WITHOUT_BARS = Set.of(StrategyIds.E5_THESIS_AND_DEADLINE, StrategyIds.E6_PRIORITY);

    private final IndicatorEngine indicators;
    private final Supplier<PatternSettings> patterns;
    private final Map<String, StrategyDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, Consumer<Run>> rules = new LinkedHashMap<>();

    public StrategyEngine(IndicatorEngine indicators) {
        this(indicators, PatternRules::inForce);
    }

    /** @param patterns the tolerances a strategy recognises patterns with as long as it has no strictness of its own */
    public StrategyEngine(IndicatorEngine indicators, Supplier<PatternSettings> patterns) {
        this.indicators = indicators;
        this.patterns = patterns;
        StrategyCatalog.definitions().forEach(definition -> definitions.put(definition.id(), definition));
        rules.put(StrategyIds.S1_EVENT_REBOUND, EntryRules::eventRebound);
        rules.put(StrategyIds.S2_TREND_PULLBACK, EntryRules::trendPullback);
        rules.put(StrategyIds.S3_BAND_REVERSION, EntryRules::bandReversion);
        rules.put(StrategyIds.S4_BREAKOUT_RETEST, EntryRules::breakoutRetest);
        rules.put(StrategyIds.S5_ENTRY_COMPARISON, run -> CompositeRules.entryComparison(this, run));
        rules.put(StrategyIds.E1_PARTIAL_PROFIT, ExitRules::partialProfit);
        rules.put(StrategyIds.E2_FAILED_BREAKOUT, run -> ExitRules.doubleTop(run, false));
        rules.put(StrategyIds.E3_NECKLINE_BREAK, run -> ExitRules.doubleTop(run, true));
        rules.put(StrategyIds.E4_MONEY_STOP, ExitRules::moneyStop);
        rules.put(StrategyIds.E4_PERCENT_STOP, ExitRules::percentStop);
        rules.put(StrategyIds.E4_SWING_LOW, ExitRules::swingLow);
        rules.put(StrategyIds.E4_ATR_TRAIL, ExitRules::atrTrail);
        rules.put(StrategyIds.E4_TIME_REVIEW, run -> ExitRules.timeCheck(run, false));
        rules.put(StrategyIds.E4_TIME_EXIT, run -> ExitRules.timeCheck(run, true));
        rules.put(StrategyIds.E5_THESIS_AND_DEADLINE, ExitRules::thesisAndDeadline);
        rules.put(StrategyIds.E6_PRIORITY, run -> CompositeRules.priority(this, run));
        CatalogStrategies.definitions().forEach(definition -> definitions.put(definition.id(), definition));
        rules.putAll(CatalogStrategies.rules());
    }

    @Override public List<StrategyDefinition> catalog() {
        return List.copyOf(definitions.values());
    }

    @Override public Optional<StrategyDefinition> definition(String strategyId) {
        return Optional.ofNullable(definitions.get(strategyId));
    }

    @Override public Optional<StrategySpec> defaults(String strategyId) {
        return definition(strategyId).map(definition -> {
            Map<String, BigDecimal> values = new TreeMap<>();
            definition.parameters().forEach(parameter -> values.put(parameter.key(), parameter.defaultValue()));
            return new StrategySpec(definition.id(), definition.ruleVersion(), values, AggregationPeriod.ONE_DAY, StrategySpec.PriceKind.LAST);
        });
    }

    @Override public List<Finding> validate(StrategySpec spec) {
        List<Finding> findings = new ArrayList<>();
        StrategyDefinition definition = definitions.get(spec.strategyId());
        if (definition == null) {
            findings.add(Finding.blocking(StrategyCodes.UNKNOWN_STRATEGY, "Unbekannte Strategie: " + spec.strategyId() + "."));
            return findings;
        }
        if (spec.ruleVersion() != definition.ruleVersion()) {
            findings.add(Finding.blocking(StrategyCodes.RULE_VERSION, definition.name() + " liegt in Regelversion "
                    + definition.ruleVersion() + " vor, verlangt ist " + spec.ruleVersion() + "."));
        }
        if (spec.signalInterval() == AggregationPeriod.ONE_SECOND) {
            findings.add(Finding.blocking(StrategyCodes.INTERVAL, "Sekundenkerzen werden für Strategien nicht unterstützt."));
        }
        spec.parameters().forEach((key, value) -> {
            if (INTERNAL_KEYS.contains(key)) return;
            Optional<StrategyParameter> parameter = definition.parameters().stream().filter(p -> p.key().equals(key)).findFirst();
            if (parameter.isEmpty()) {
                findings.add(Finding.blocking(StrategyCodes.PARAMETER_UNKNOWN, definition.name() + " kennt den Parameter „" + key + "“ nicht."));
            } else if (!parameter.get().accepts(value)) {
                findings.add(Finding.blocking(StrategyCodes.PARAMETER_RANGE, !parameter.get().choices().isEmpty()
                        ? parameter.get().label() + ": Die Auswahl " + value + " gibt es nicht." : parameter.get().label() + ": " + value
                        + " liegt außerhalb von " + parameter.get().minimum() + " bis " + parameter.get().maximum() + "."));
            }
        });
        return findings;
    }

    @Override public StrategySpec fixed(StrategySpec spec) {
        StrategyDefinition definition = definitions.get(spec.strategyId());
        return definition == null ? spec : PatternSignals.fixed(spec, definition, patterns.get());
    }

    @Override public StrategyEvaluation evaluate(StrategySpec spec, StrategyContext context) {
        List<Finding> findings = new ArrayList<>(validate(spec));
        if (!Finding.anyBlocks(findings)) findings.addAll(dataFindings(spec, context));
        if (Finding.anyBlocks(findings)) {
            return new StrategyEvaluation(spec, context.asOf(), carried(spec, context, Set.of()), List.of(), findings);
        }
        Run run = execute(spec, context, null);
        findings.addAll(run.findings);

        List<Observation> observations = new ArrayList<>();
        run.watches.forEach(watch -> observations.add(watch.toObservation()));
        observations.addAll(run.nested);
        Set<ObservationId> present = new HashSet<>();
        observations.forEach(observation -> present.add(observation.id()));
        observations.addAll(carried(spec, context, present));

        Set<ObservationId> alreadyConfirmed = new HashSet<>();
        for (Observation known : context.known()) {
            if (known.state() == Observation.State.CONFIRMED) alreadyConfirmed.add(known.id());
        }
        boolean entry = run.definition.kind() == StrategyDefinition.Kind.ENTRY;
        int validBars = entry ? run.whole("validBars") : 1;
        List<StrategySignal> signals = new ArrayList<>();
        for (StrategySignal signal : run.signals.values()) {
            if (alreadyConfirmed.contains(signal.observation())) continue;
            if (entry) {
                int later = 0;
                for (Instant closed : run.closedAt) {
                    if (closed.isAfter(signal.confirmedAt())) later++;
                }
                if (later >= validBars) {
                    findings.add(Finding.info(StrategyCodes.SIGNAL_EXPIRED, "Das Signal vom " + signal.confirmedAt()
                            + " ist abgelaufen: seither " + later + " weitere Kerze(n) geschlossen."));
                    continue;
                }
                ThesisState block = run.thesisBlock(context.asOf());
                if (block != null) {
                    Finding reason = run.thesisFinding(block);
                    if (!Finding.contains(findings, reason.code())) findings.add(reason);
                    continue;
                }
            }
            signals.add(signal);
        }
        return new StrategyEvaluation(spec, context.asOf(), observations, signals, findings);
    }

    /**
     * Every signal the rule confirms anywhere in the history known at {@code context.asOf()},
     * oldest first: what a bar-by-bar replay would have received, in one pass. Each signal still
     * rests on the bars up to its own confirmation only.
     */
    public StrategyEvaluation scan(StrategySpec spec, StrategyContext context) {
        List<Finding> findings = new ArrayList<>(validate(spec));
        if (!Finding.anyBlocks(findings)) findings.addAll(dataFindings(spec, context));
        if (Finding.anyBlocks(findings)) return new StrategyEvaluation(spec, context.asOf(), List.of(), List.of(), findings);
        Run run = execute(spec, context, null);
        findings.addAll(run.findings);
        List<Observation> observations = new ArrayList<>();
        run.watches.forEach(watch -> observations.add(watch.toObservation()));
        observations.addAll(run.nested);
        List<StrategySignal> signals = new ArrayList<>(run.signals.values());
        signals.sort(Comparator.comparing(StrategySignal::confirmedAt));
        return new StrategyEvaluation(spec, context.asOf(), observations, signals, findings);
    }

    /** Run one rule; the caller has validated the spec. */
    Run execute(StrategySpec spec, StrategyContext context, Instant notBefore) {
        Run run = new Run(spec, definitions.get(spec.strategyId()), context, indicators, patterns.get(), notBefore);
        rules.get(spec.strategyId()).accept(run);
        return run;
    }

    /** Known observations the recomputation did not produce again: resets, and results whose bars left the loaded window. */
    private List<Observation> carried(StrategySpec spec, StrategyContext context, Set<ObservationId> present) {
        List<Observation> kept = new ArrayList<>();
        boolean composite = StrategyIds.E6_PRIORITY.equals(spec.strategyId());
        for (Observation known : context.known()) {
            if (present.contains(known.id()) || known.state() == Observation.State.WATCHING) continue;
            boolean own = known.spec().strategyId().equals(spec.strategyId())
                    || composite && ExitRules.isExit(known.spec().strategyId());
            if (own) kept.add(known);
        }
        return kept;
    }

    private List<Finding> dataFindings(StrategySpec spec, StrategyContext context) {
        List<Finding> findings = new ArrayList<>();
        StrategyDefinition definition = definitions.get(spec.strategyId());
        BarSeries series = context.signalBars();
        boolean needsBars = !WITHOUT_BARS.contains(spec.strategyId());
        if (series.period() != spec.signalInterval()) {
            findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Verlangt sind Kerzen im Intervall " + spec.signalInterval()
                    + ", geliefert wurden " + series.period() + "."));
            return findings;
        }
        if (needsBars && (series.quality() == DataQuality.UNAVAILABLE || series.isEmpty())) {
            findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Keine Kerzen für " + definition.name() + " verfügbar."));
            return findings;
        }
        if (needsBars && !series.quality().fresh()) {
            String text = "Die Kursdaten sind nicht frisch (" + series.quality().label() + ")";
            findings.add(definition.kind() == StrategyDefinition.Kind.EXIT
                    ? Finding.warning(Finding.Codes.DATA_STALE, text + "; Ausstiege werden auf dem letzten bekannten Stand geprüft.")
                    : Finding.blocking(Finding.Codes.DATA_STALE, text + "; kein neues Einstiegssignal."));
        }
        if (!series.isEmpty() && !series.bars().get(series.bars().size() - 1).closed()) {
            findings.add(Finding.info(Finding.Codes.BAR_NOT_CLOSED, "Die laufende Kerze ist nicht abgeschlossen und bestätigt kein Signal."));
        }
        if (series.gaps()) {
            findings.add(Finding.warning(StrategyCodes.DATA_GAPS, "Die Kursreihe hat bekannte Lücken; Signale in diesem Bereich sind unsicher."));
        }
        return findings;
    }

    @Override public List<PatternMatch> patterns(BarSeries bars, Instant asOf) {
        List<Candle> candles = bars.until(asOf).closedCandles();
        int n = candles.size();
        if (n < 5) return List.of();
        Instant[] closedAt = Run.closeTimes(candles, bars);
        double[] high = new double[n];
        double[] low = new double[n];
        double[] close = new double[n];
        for (int i = 0; i < n; i++) {
            high[i] = candles.get(i).high().doubleValue();
            low[i] = candles.get(i).low().doubleValue();
            close[i] = candles.get(i).close().doubleValue();
        }
        List<PatternMatch> matches = new ArrayList<>();
        DoubleTops.Settings settings = DoubleTops.Settings.defaults();
        for (SwingPoints.Swing swing : SwingPoints.highs(high, settings.strength())) {
            matches.add(new PatternMatch("swing-high", "Swing-Hoch", List.of(point("high", candles, swing.index(), swing.price())),
                    closedAt[swing.confirmedIndex()], Map.of("high", Run.decimal(swing.price())), true));
        }
        for (SwingPoints.Swing swing : SwingPoints.lows(low, settings.strength())) {
            matches.add(new PatternMatch("swing-low", "Swing-Tief", List.of(point("low", candles, swing.index(), swing.price())),
                    closedAt[swing.confirmedIndex()], Map.of("low", Run.decimal(swing.price())), false));
        }
        if (n >= 15) {
            double[] atr = indicators.compute(new IndicatorSpec(IndicatorType.ATR, Map.of("period", 14.0)), candles).line("value").orElseThrow().values();
            for (DoubleTops.Formation formation : DoubleTops.find(high, low, close, atr, settings)) {
                Map<String, BigDecimal> levels = Map.of("firstHigh", Run.decimal(formation.first().price()),
                        "secondHigh", Run.decimal(formation.second().price()), "neckline", Run.decimal(formation.neckline()));
                List<PatternMatch.Point> points = List.of(point("firstHigh", candles, formation.first().index(), formation.first().price()),
                        point("neckline", candles, formation.troughIndex(), formation.neckline()),
                        point("secondHigh", candles, formation.second().index(), formation.second().price()));
                matches.add(new PatternMatch("double-top", "Doppeltop (zweiter gescheiterter Ausbruch)", points,
                        closedAt[formation.confirmedIndex()], levels, true));
                if (formation.necklineBreakIndex() >= 0) {
                    int broken = formation.necklineBreakIndex();
                    List<PatternMatch.Point> withBreak = new ArrayList<>(points);
                    withBreak.add(point("break", candles, broken, close[broken]));
                    matches.add(new PatternMatch("neckline-break", "Bruch der Nackenlinie", withBreak, closedAt[broken], levels, true));
                }
            }
        }
        matches.sort(Comparator.comparing(PatternMatch::confirmedAt));
        return matches;
    }

    private static PatternMatch.Point point(String role, List<Candle> candles, int index, double price) {
        return new PatternMatch.Point(role, candles.get(index).time(), Run.decimal(price));
    }

    @Override public List<CoverageRow> coverage() {
        return StrategyCatalog.coverage();
    }

    @Override public StrategyReview review(ReviewRequest request) {
        return new StrategyReviewer(this, indicators).review(request);
    }

    @Override public TryOut tryOut(ReviewRequest request, String strategyId) {
        return new StrategyReviewer(this, indicators).tryOut(request, strategyId);
    }
}
