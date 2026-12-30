package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * One evaluation in progress: the finished bars known at the evaluation time as arrays, the
 * parameters, and the observations and signals a rule collects. Every rule walks the bars from
 * old to new and decides at bar {@code i} from bars up to {@code i} only, so the same history
 * always yields the same observations with the same ids, whatever is appended later.
 */
final class Run {
    /** Key in a spec that asks a chart rule for its counter signals instead of its buys, see {@link StrategyScan#sells}. */
    static final String COUNTER = "counter";
    /** Once an adjustable parameter of the chart rules; specs stored with it stay readable, and it no longer changes anything. */
    static final String DIRECTION = "direction";

    final StrategySpec spec;
    final StrategyDefinition definition;
    final StrategyContext context;
    final IndicatorEngine indicators;
    /** The tolerances the chart recognises patterns with. */
    final PatternSettings patterns;
    final TradingCalendar calendar;
    final List<Candle> bars;
    final int n;
    final Instant[] closedAt;
    final double[] open;
    final double[] high;
    final double[] low;
    final double[] close;
    /** Nothing starts at or before this moment: the plan did not exist yet or the user reset the observation. */
    final Instant notBefore;
    final int generation;
    final String listingId;
    final PlanId planId;
    final List<Finding> findings = new ArrayList<>();
    final List<Watch> watches = new ArrayList<>();
    final Map<ObservationId, StrategySignal> signals = new LinkedHashMap<>();
    /** Observations of nested rules, e.g. the exits a priority run collects. */
    final List<Observation> nested = new ArrayList<>();

    /** One observation while the rule follows it. */
    final class Watch {
        final StrategySpec owner;
        final Instant startedAt;
        final int startIndex;
        final Map<String, BigDecimal> levels = new TreeMap<>();
        final List<String> text = new ArrayList<>();
        Instant endsAt;
        Observation.State state = Observation.State.WATCHING;
        Instant confirmedAt;

        private Watch(StrategySpec owner, Instant startedAt, int startIndex) {
            this.owner = owner;
            this.startedAt = startedAt;
            this.startIndex = startIndex;
        }

        Watch level(String name, double value) {
            if (!Double.isNaN(value)) levels.put(name, decimal(value));
            return this;
        }

        Watch say(String line) {
            text.add(line);
            return this;
        }

        boolean watching() {
            return state == Observation.State.WATCHING;
        }

        void end(Observation.State ended, String reason) {
            state = ended;
            if (reason != null) text.add(reason);
        }

        ObservationId id() {
            return Observation.idFor(owner, listingId, planId, startedAt, generation);
        }

        Observation toObservation() {
            return new Observation(id(), owner, listingId, planId, state, startedAt, confirmedAt, endsAt, levels, text);
        }
    }

    Run(StrategySpec spec, StrategyDefinition definition, StrategyContext context, IndicatorEngine indicators, PatternSettings patterns,
        Instant notBeforeOverride) {
        this.spec = spec;
        this.definition = definition;
        this.context = context;
        this.indicators = indicators;
        this.patterns = patterns;
        BarSeries series = context.signalBars();
        this.calendar = context.calendar() != null ? context.calendar()
                : TradingCalendar.weekdays(series.zone(), LocalTime.MIN, LocalTime.MAX, null);
        this.bars = series.until(context.asOf()).closedCandles();
        this.n = bars.size();
        this.closedAt = closeTimes(bars, series);
        this.open = new double[n];
        this.high = new double[n];
        this.low = new double[n];
        this.close = new double[n];
        for (int i = 0; i < n; i++) {
            Candle candle = bars.get(i);
            open[i] = candle.open().doubleValue();
            high[i] = candle.high().doubleValue();
            low[i] = candle.low().doubleValue();
            close[i] = candle.close().doubleValue();
        }
        this.listingId = series.listing().id().value();
        this.planId = context.plan().map(TradePlan::id).orElse(null);
        Instant floor = context.plan().map(plan -> plan.versions().get(0).createdAt()).orElse(Instant.MIN);
        int resets = 0;
        for (Observation known : context.known()) {
            if (!ObservationResets.isReset(known) || !known.spec().strategyId().equals(spec.strategyId())) continue;
            if (!listingId.equals(known.listingId()) || !java.util.Objects.equals(planId, known.planId())) continue;
            resets++;
            Instant at = Instant.ofEpochSecond(known.levels().get(ObservationResets.RESET_AT).longValue());
            if (at.isAfter(floor)) floor = at;
        }
        if (notBeforeOverride != null && notBeforeOverride.isAfter(floor)) floor = notBeforeOverride;
        this.notBefore = floor;
        this.generation = resets;
    }

    /** Close of each bar: the start of its successor or one nominal interval after its start, whichever is first. */
    static Instant[] closeTimes(List<Candle> candles, BarSeries series) {
        Instant[] times = new Instant[candles.size()];
        for (int i = 0; i < times.length; i++) {
            Instant end = candles.get(i).time().plus(BarSeries.nominal(series.period()));
            if (i + 1 < times.length && candles.get(i + 1).time().isBefore(end)) end = candles.get(i + 1).time();
            times[i] = end;
        }
        return times;
    }

    // ── Parameters ──────────────────────────────────────────────

    double number(String key) {
        BigDecimal given = spec.parameters().get(key);
        if (given != null) return given.doubleValue();
        for (StrategyParameter parameter : definition.parameters()) {
            if (parameter.key().equals(key)) return parameter.defaultValue().doubleValue();
        }
        throw new IllegalArgumentException("Unknown parameter " + key + " of " + definition.id());
    }

    int whole(String key) {
        return (int) Math.rint(number(key));
    }

    boolean flag(String key) {
        return number(key) >= 0.5;
    }

    boolean counterSide() {
        return spec.parameters().containsKey(COUNTER);
    }

    // ── Indicators ──────────────────────────────────────────────

    double[] indicator(IndicatorType type, String line, List<Candle> candles, Map<String, Double> parameters) {
        return indicators.compute(new IndicatorSpec(type, parameters), candles).line(line).orElseThrow().values();
    }

    double[] atr(int period) {
        return indicator(IndicatorType.ATR, "value", bars, Map.of("period", (double) period));
    }

    // ── Observations and signals ────────────────────────────────

    Watch watch(int startIndex) {
        return watch(spec, closedAt[startIndex], startIndex);
    }

    Watch watch(StrategySpec owner, Instant startedAt, int startIndex) {
        Watch watch = new Watch(owner, startedAt, startIndex);
        watches.add(watch);
        return watch;
    }

    void confirm(Watch watch, StrategySignal.Type type, Direction direction, OrderIntent intent, Instant confirmedAt,
                 Double reference, Double target) {
        watch.state = Observation.State.CONFIRMED;
        watch.confirmedAt = confirmedAt;
        signals.put(watch.id(), new StrategySignal(watch.id(), spec.strategyId(), definition.ruleVersion(), type, direction,
                intent, confirmedAt, reference == null ? null : decimal(reference), target == null ? null : decimal(target),
                List.copyOf(watch.text), List.of()));
    }

    boolean mayStart(int index) {
        return closedAt[index].isAfter(notBefore);
    }

    // ── Thesis ──────────────────────────────────────────────────

    /** The state that forbids an entry at a moment; {@code null} when the thesis allows it or the run has no plan. */
    ThesisState thesisBlock(Instant at) {
        Optional<PlanVersion> version = context.plan().flatMap(plan -> plan.versionAt(at));
        if (version.isEmpty()) return null;
        ThesisState state = version.get().state();
        if (state != ThesisState.ACTIVE) return state;
        LocalDate deadline = version.get().thesis().deadline();
        if (deadline != null && calendar.dayOf(at).isAfter(deadline)) return ThesisState.EXPIRED;
        return null;
    }

    Finding thesisFinding(ThesisState state) {
        return state == ThesisState.REFUTED
                ? Finding.warning(Finding.Codes.THESIS_REFUTED, "Die These ist widerlegt; kein Einstieg.")
                : state == ThesisState.CLOSED
                ? Finding.warning(Finding.Codes.THESIS_REFUTED, "Der Plan ist abgeschlossen; kein Einstieg.")
                : Finding.warning(Finding.Codes.DEADLINE_PASSED, "Die Frist der These ist abgelaufen; kein Einstieg.");
    }

    /** End a watch because the thesis no longer allows an entry; returns true when it did. */
    boolean endOnThesis(Watch watch, Instant at) {
        ThesisState block = thesisBlock(at);
        if (block == null) return false;
        if (watch != null && watch.watching()) {
            watch.end(block == ThesisState.EXPIRED ? Observation.State.EXPIRED : Observation.State.DISCARDED,
                    thesisFinding(block).message());
        }
        if (!Finding.contains(findings, thesisFinding(block).code())) findings.add(thesisFinding(block));
        return true;
    }

    /** Every strategy buys and only buys: report a plan that expects falling prices as not supported. */
    boolean longOnly() {
        boolean isShort = context.plan().flatMap(plan -> plan.versionAt(context.asOf()))
                .map(version -> version.thesis().direction() == Direction.SHORT).orElse(false);
        if (isShort) {
            findings.add(Finding.blocking(StrategyCodes.DIRECTION_UNSUPPORTED,
                    "„" + definition.name() + "“ kauft nur, der Plan setzt aber auf fallende Kurse."));
        }
        return !isShort;
    }

    void tooShort(String what, int have, int need) {
        findings.add(Finding.blocking(Finding.Codes.HISTORY_TOO_SHORT,
                "Zu wenig Historie: " + have + " von " + need + " " + what + "."));
    }

    static BigDecimal decimal(double value) {
        return new BigDecimal(BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
    }

    /** "96,80": a price keeps its cents. */
    static String price(double value) {
        return AlertText.price(BigDecimal.valueOf(value));
    }

    static String text(double value) {
        // Nobody reads the fourth decimal of a price of a hundred; that of a warrant for cents matters.
        return BigDecimal.valueOf(value).setScale(Math.abs(value) >= 10 ? 2 : 4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',').replace('-', '−');
    }
}
