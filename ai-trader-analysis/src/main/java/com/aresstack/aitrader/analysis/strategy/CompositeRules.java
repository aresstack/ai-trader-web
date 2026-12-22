package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** S5 and E6: rules that run other rules on the same data and set their results side by side. */
final class CompositeRules {
    static final int VARIANT_IMMEDIATE = 0;
    static final int VARIANT_CONFIRMED = 1;
    static final int VARIANT_RETEST = 2;
    private static final String[] VARIANT_NAMES = {"Sofortiger Einstieg", "Einstieg nach Chartbestätigung", "Einstieg nach Rücktest"};

    private CompositeRules() {
    }

    // ── S5: three entries for one thesis fixed in time ──────────

    static void entryComparison(StrategyEngine engine, Run run) {
        if (run.context.plan().isEmpty()) {
            run.findings.add(Finding.blocking(StrategyCodes.THESIS_REQUIRED,
                    "Der Einstiegsvergleich braucht einen Handelsplan mit zeitlich fixierter These."));
            return;
        }
        TradePlan plan = run.context.plan().get();
        Instant anchor = run.notBefore;
        int last = -1;
        for (int i = 0; i < run.n && !run.closedAt[i].isAfter(anchor); i++) last = i;
        Double reference = last >= 0 ? Double.valueOf(run.close[last]) : last + 1 < run.n ? Double.valueOf(run.open[last + 1]) : null;
        double highest = Double.NaN;
        for (int i = last + 1; i < run.n; i++) highest = Double.isNaN(highest) ? run.high[i] : Math.max(highest, run.high[i]);
        double missed = reference == null || Double.isNaN(highest) ? 0 : (highest / reference - 1) * 100;

        Run.Watch immediate = variant(run, VARIANT_IMMEDIATE, anchor)
                .say(VARIANT_NAMES[VARIANT_IMMEDIATE] + ": erster ausführbarer Kurs nach der These; letzter bekannter Schluss "
                        + (reference == null ? "fehlt" : Run.text(reference)) + ".");
        if (reference != null) immediate.level("entryReference", reference);
        run.confirm(immediate, StrategySignal.Type.ENTRY, direction(plan, anchor), OrderIntent.ENTRY, anchor, reference, null);

        String confirmationId = plan.versionAt(run.context.asOf()).flatMap(PlanVersion::entry).map(StrategySpec::strategyId)
                .filter(id -> id.equals(StrategyIds.S1_EVENT_REBOUND) || id.equals(StrategyIds.S2_TREND_PULLBACK)
                        || id.equals(StrategyIds.S3_BAND_REVERSION))
                .orElse(run.whole("confirmation") == 2 ? StrategyIds.S2_TREND_PULLBACK : StrategyIds.S1_EVENT_REBOUND);
        nested(engine, run, VARIANT_CONFIRMED, confirmationId, anchor, reference, missed);
        nested(engine, run, VARIANT_RETEST, StrategyIds.S4_BREAKOUT_RETEST, anchor, reference, missed);
    }

    private static Direction direction(TradePlan plan, Instant at) {
        return plan.versionAt(at).map(version -> version.thesis().direction()).orElse(Direction.LONG);
    }

    private static Run.Watch variant(Run run, int variant, Instant startedAt) {
        return run.watch(run.spec.with("variant", BigDecimal.valueOf(variant)), startedAt, 0);
    }

    private static void nested(StrategyEngine engine, Run run, int variant, String strategyId, Instant anchor, Double reference, double missed) {
        Optional<StrategySpec> defaults = engine.defaults(strategyId);
        if (defaults.isEmpty()) return;
        StrategySpec spec = new StrategySpec(strategyId, defaults.get().ruleVersion(), defaults.get().parameters(),
                run.spec.signalInterval(), run.spec.priceKind());
        Run inner = engine.execute(spec, run.context, anchor);
        for (Finding finding : inner.findings) {
            if (finding.blocks()) run.findings.add(finding);
        }
        Run.Watch source = inner.watches.stream().filter(watch -> watch.state == Observation.State.CONFIRMED).findFirst().orElse(null);
        if (source != null) {
            StrategySignal signal = inner.signals.get(source.id());
            Run.Watch watch = variant(run, variant, source.startedAt);
            watch.levels.putAll(source.levels);
            watch.say(VARIANT_NAMES[variant] + " (" + inner.definition.name() + "):");
            source.text.forEach(watch::say);
            double entry = signal.referencePrice().doubleValue();
            if (reference != null) watch.level("moveBeforeEntryPercent", (entry / reference - 1) * 100);
            run.confirm(watch, StrategySignal.Type.ENTRY, Direction.LONG, OrderIntent.ENTRY, signal.confirmedAt(), entry,
                    signal.target() == null ? null : signal.target().doubleValue());
            return;
        }
        Run.Watch watch = variant(run, variant, anchor).level("missedMovePercent", missed)
                .say(VARIANT_NAMES[variant] + " (" + inner.definition.name() + "): kein Signal; entgangene Bewegung seit der These bis "
                        + Run.text(missed) + " %.");
        if (run.thesisBlock(run.context.asOf()) != null) watch.end(Observation.State.EXPIRED, "These nicht mehr aktiv; der Einstieg ist ausgeblieben.");
        run.findings.add(Finding.info(StrategyCodes.ENTRY_MISSED, VARIANT_NAMES[variant] + ": ausgebliebener Einstieg, entgangene Bewegung bis "
                + Run.text(missed) + " %."));
    }

    // ── E6: all exits of a plan in their order of precedence ────

    static void priority(StrategyEngine engine, Run run) {
        if (run.context.plan().isEmpty()) {
            run.findings.add(Finding.blocking(StrategyCodes.THESIS_REQUIRED, "Die Rangfolge der Ausstiege braucht einen Handelsplan."));
            return;
        }
        List<StrategySpec> exits = new ArrayList<>(run.context.plan().get().versionAt(run.context.asOf())
                .map(PlanVersion::exits).orElse(List.of()));
        if (exits.stream().noneMatch(spec -> spec.strategyId().equals(StrategyIds.E5_THESIS_AND_DEADLINE))) {
            engine.defaults(StrategyIds.E5_THESIS_AND_DEADLINE).ifPresent(spec -> exits.add(new StrategySpec(spec.strategyId(),
                    spec.ruleVersion(), spec.parameters(), run.spec.signalInterval(), spec.priceKind())));
        }
        List<StrategySignal> collected = new ArrayList<>();
        for (StrategySpec exit : exits) {
            if (!ExitRules.isExit(exit.strategyId()) || engine.definition(exit.strategyId()).isEmpty()) continue;
            if (exit.signalInterval() != run.spec.signalInterval()) {
                run.findings.add(Finding.warning(StrategyCodes.SKIPPED, engine.definition(exit.strategyId()).get().name()
                        + " arbeitet auf " + exit.signalInterval() + " und wird in diesem Lauf (" + run.spec.signalInterval() + ") nicht ausgewertet."));
                continue;
            }
            Run inner = engine.execute(exit, run.context, null);
            inner.watches.forEach(watch -> run.nested.add(watch.toObservation()));
            collected.addAll(inner.signals.values());
            run.findings.addAll(inner.findings);
        }
        collected.sort(Comparator.comparingInt((StrategySignal signal) -> signal.intent().priority()).thenComparing(StrategySignal::confirmedAt));
        collected.forEach(signal -> run.signals.put(signal.observation(), signal));
        for (int a = 0; a < collected.size(); a++) {
            for (int b = a + 1; b < collected.size(); b++) {
                StrategySignal first = collected.get(a);
                StrategySignal second = collected.get(b);
                if (first.confirmedAt().equals(second.confirmedAt()) && first.intent().riskReducing() != second.intent().riskReducing()) {
                    run.findings.add(Finding.warning(Finding.Codes.INTRABAR_AMBIGUOUS, "Innerhalb derselben Kerze: "
                            + first.intent().label() + " und " + second.intent().label()
                            + ". Reihenfolge unbekannt; konservativ gilt " + first.intent().label() + " zuerst, günstig "
                            + second.intent().label() + " zuerst."));
                    return;
                }
            }
        }
    }
}
