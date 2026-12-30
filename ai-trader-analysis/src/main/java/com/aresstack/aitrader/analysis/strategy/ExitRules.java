package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.analysis.pattern.DoubleTops;
import com.aresstack.aitrader.analysis.pattern.SwingPoints;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

/**
 * The exit rules E1 to E5. Price rules read the bars of the instrument the position's entry
 * price refers to; each watches one position from its entry and fires once.
 */
final class ExitRules {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMANY);

    private ExitRules() {
    }

    private static StrategyContext.Position position(Run run) {
        if (run.context.position().isEmpty()) {
            run.findings.add(Finding.blocking(StrategyCodes.POSITION_REQUIRED,
                    "„" + definitionName(run) + "“ lässt sich nur an einer Position prüfen, von der Kaufzeit und Kaufkurs bekannt sind."));
            return null;
        }
        StrategyContext.Position position = run.context.position().get();
        if (position.entryTime() == null || position.entryPrice() == null || position.entryPrice().signum() <= 0) {
            run.findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Kaufzeit oder Kaufkurs der Position fehlen."));
            return null;
        }
        return position;
    }

    private static String definitionName(Run run) {
        return run.definition.name();
    }

    /** First bar that closed after the entry. */
    private static int entryIndex(Run run, StrategyContext.Position position) {
        int index = 0;
        while (index < run.n && !run.closedAt[index].isAfter(position.entryTime())) index++;
        return index;
    }

    private static Run.Watch watchPosition(Run run, StrategyContext.Position position, int entryIndex) {
        return run.watch(run.spec, position.entryTime(), entryIndex).level("entryPrice", position.entryPrice().doubleValue());
    }

    private static void fire(Run run, Run.Watch watch, StrategySignal.Type type, OrderIntent intent, int i) {
        run.confirm(watch, type, Direction.LONG, intent, run.closedAt[i], run.close[i], null);
    }

    // ── E1: partial profit ──────────────────────────────────────

    static void partialProfit(Run run) {
        StrategyContext.Position position = position(run);
        if (position == null) return;
        double entry = position.entryPrice().doubleValue();
        double target = entry * (1 + run.number("targetPercent") / 100.0);
        int from = entryIndex(run, position);
        Run.Watch watch = watchPosition(run, position, from).level("targetPrice", target).level("fractionPercent", run.number("fractionPercent"));
        for (int i = from; i < run.n; i++) {
            if (run.close[i] < target) continue;
            watch.say("Der Schlusskurs " + Run.price(run.close[i]) + " hat dein erstes Ziel bei " + Run.price(target) + " erreicht, "
                    + Run.text(run.number("targetPercent")) + " % über dem Kauf bei " + Run.price(entry) + ".")
                    .say("Jetzt kannst du " + Run.text(run.number("fractionPercent")) + " % der Stücke verkaufen und den Rest weiterlaufen lassen.");
            fire(run, watch, StrategySignal.Type.EXIT, OrderIntent.PARTIAL_PROFIT, i);
            return;
        }
    }

    // ── E4: protective variants ─────────────────────────────────

    static void moneyStop(Run run) {
        StrategyContext.Position position = position(run);
        if (position == null) return;
        if (position.quantity() == null || position.quantity().signum() <= 0) {
            run.findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Die Stückzahl der Position fehlt."));
            return;
        }
        double quantity = position.quantity().doubleValue();
        double stake = position.stake() != null ? position.stake().doubleValue() : quantity * position.entryPrice().doubleValue();
        double limit = run.number("maxLoss");
        double costs = run.number("exitCosts");
        int from = entryIndex(run, position);
        Run.Watch watch = watchPosition(run, position, from).level("stake", stake).level("maxLoss", limit)
                .level("stopPrice", (stake - limit + costs) / quantity);
        for (int i = from; i < run.n; i++) {
            double loss = stake - (quantity * run.close[i] - costs);
            if (loss < limit) continue;
            watch.level("loss", loss).say("Beim Schlusskurs " + Run.price(run.close[i]) + " liegst du nach Kosten " + Run.price(loss) + " € im Minus, deine Grenze waren "
                    + Run.text(limit) + " €.");
            fire(run, watch, StrategySignal.Type.EXIT, OrderIntent.RISK_EXIT, i);
            return;
        }
    }

    static void percentStop(Run run) {
        StrategyContext.Position position = position(run);
        if (position == null) return;
        double entry = position.entryPrice().doubleValue();
        double stop = entry * (1 - run.number("lossPercent") / 100.0);
        int from = entryIndex(run, position);
        Run.Watch watch = watchPosition(run, position, from).level("stopPrice", stop);
        for (int i = from; i < run.n; i++) {
            if (run.close[i] > stop) continue;
            watch.say("Der Schlusskurs " + Run.price(run.close[i]) + " liegt " + Run.text(run.number("lossPercent"))
                    + " % oder mehr unter dem Kauf bei " + Run.price(entry) + ".");
            fire(run, watch, StrategySignal.Type.EXIT, OrderIntent.RISK_EXIT, i);
            return;
        }
    }

    static void swingLow(Run run) {
        StrategyContext.Position position = position(run);
        if (position == null) return;
        int strength = run.whole("swingStrength");
        if (run.n < 2 * strength + 1) {
            run.tooShort("fertigen Kerzen, um ein Tief zu erkennen", run.n, 2 * strength + 1);
            return;
        }
        List<SwingPoints.Swing> lows = SwingPoints.lows(run.low, strength);
        int from = entryIndex(run, position);
        Run.Watch watch = watchPosition(run, position, from);
        for (int i = from; i < run.n; i++) {
            SwingPoints.Swing last = SwingPoints.lastConfirmed(lows, i);
            if (last == null) continue;
            watch.level("swingLow", last.price());
            if (run.close[i] >= last.price()) continue;
            watch.say("Der Schlusskurs " + Run.price(run.close[i]) + " liegt unter dem letzten Tief bei " + Run.price(last.price()) + ".");
            fire(run, watch, StrategySignal.Type.EXIT, OrderIntent.RISK_EXIT, i);
            return;
        }
    }

    static void atrTrail(Run run) {
        StrategyContext.Position position = position(run);
        if (position == null) return;
        int period = run.whole("atrPeriod");
        double multiple = run.number("atrMultiple");
        if (run.n < period + 1) {
            run.tooShort("fertigen Kerzen für die übliche Tagesschwankung", run.n, period + 1);
            return;
        }
        double[] atr = run.atr(period);
        int from = entryIndex(run, position);
        Run.Watch watch = watchPosition(run, position, from);
        double highestClose = Double.NEGATIVE_INFINITY;
        double level = Double.NaN;
        for (int i = from; i < run.n; i++) {
            if (!Double.isNaN(level) && run.close[i] < level) {
                watch.say("Der Schlusskurs " + Run.price(run.close[i]) + " liegt unter dem mitgezogenen Stopp bei " + Run.price(level)
                        + ". Der höchste Schlusskurs seit dem Kauf war " + Run.price(highestClose) + ", der Stopp folgt ihm im Abstand von "
                        + Run.text(multiple) + " üblichen Tagesschwankungen.");
                fire(run, watch, StrategySignal.Type.EXIT, OrderIntent.RISK_EXIT, i);
                return;
            }
            highestClose = Math.max(highestClose, run.close[i]);
            if (Double.isNaN(atr[i])) continue;
            double candidate = highestClose - multiple * atr[i];
            // A long trailing level only ever rises.
            if (Double.isNaN(level) || candidate > level) level = candidate;
            watch.level("trailLevel", level).level("highestClose", highestClose);
        }
    }

    static void timeCheck(Run run, boolean mandatory) {
        StrategyContext.Position position = position(run);
        if (position == null) return;
        int days = run.whole("days");
        double entry = position.entryPrice().doubleValue();
        double needed = entry * (1 + run.number("minMovePercent") / 100.0);
        LocalDate entryDay = run.calendar.dayOf(position.entryTime());
        LocalDate due = run.calendar.plusTradingDays(entryDay, days);
        int from = entryIndex(run, position);
        Run.Watch watch = watchPosition(run, position, from).level("requiredPrice", needed);
        watch.endsAt = run.calendar.sessionEnd(due);
        double best = Double.NEGATIVE_INFINITY;
        for (int i = from; i < run.n; i++) {
            best = Math.max(best, run.close[i]);
            if (best >= needed) {
                watch.end(Observation.State.DISCARDED, "Der Kurs ist weit genug gestiegen (Schlusskurs " + Run.price(best) + "), die Frist spielt keine Rolle mehr.");
                return;
            }
            // Count the bar by the day it closes into; a daily bar of the due day counts once it is finished.
            LocalDate day = run.calendar.dayOf(run.bars.get(i).time());
            if (run.calendar.tradingDaysBetween(entryDay, day) < days) continue;
            watch.say("In " + days + " Handelstagen seit dem Kauf hat sich zu wenig getan: höchster Schlusskurs " + Run.price(best)
                    + ", nötig wären " + Run.price(needed) + ".")
                    .say(mandatory ? "Dein Plan verkauft dann." : "Prüfe, ob der Grund für den Kauf noch gilt. Verkaufen musst du nicht.");
            fire(run, watch, mandatory ? StrategySignal.Type.EXIT : StrategySignal.Type.WARNING, OrderIntent.TIME_EXIT, i);
            return;
        }
    }

    // ── E2 and E3: second failed breakout and neckline ──────────

    static void doubleTop(Run run, boolean neckline) {
        int period = run.whole("atrPeriod");
        DoubleTops.Settings settings = new DoubleTops.Settings(run.whole("swingStrength"), run.number("toleranceAtr"),
                run.number("depthAtr"), run.whole("lookback"), run.whole("maxBarsAfter"));
        int need = Math.max(period + 1, 4 * settings.strength() + 3);
        if (run.n < need) {
            run.tooShort("fertigen Kerzen, um zwei Hochs zu erkennen", run.n, need);
            return;
        }
        Instant entry = run.context.position().map(StrategyContext.Position::entryTime).orElse(null);
        double[] atr = run.atr(period);
        for (DoubleTops.Formation formation : DoubleTops.find(run.high, run.low, run.close, atr, settings)) {
            int confirmed = formation.confirmedIndex();
            if (entry != null && !run.closedAt[confirmed].isAfter(entry)) continue;
            if (!run.mayStart(confirmed)) continue;
            Run.Watch watch = run.watch(run.spec, run.closedAt[formation.second().index()], formation.second().index())
                    .level("firstHigh", formation.first().price()).level("secondHigh", formation.second().price())
                    .level("neckline", formation.neckline()).level("atr", formation.atr());
            // What made the rule speak comes first, for whoever reads only one sentence.
            if (neckline && formation.necklineBreakIndex() >= 0) {
                watch.say("Der Schlusskurs " + Run.price(run.close[formation.necklineBreakIndex()]) + " liegt unter dem Tief zwischen zwei gleich hohen Hochs, "
                        + Run.price(formation.neckline()) + ".");
            }
            watch.say("Der Kurs ist zweimal fast an derselben Stelle umgekehrt, bei " + Run.price(formation.first().price()) + " und bei "
                    + Run.price(formation.second().price()) + ".").say("Dazwischen fiel er auf " + Run.price(formation.neckline()) + ".");
            if (!neckline) {
                run.confirm(watch, StrategySignal.Type.WARNING, Direction.LONG, OrderIntent.PATTERN_EXIT,
                        run.closedAt[confirmed], run.close[confirmed], null);
                if (formation.discardedIndex() >= 0) watch.say("Später schloss er doch darüber, die Warnung gilt nicht mehr.");
                continue;
            }
            if (formation.necklineBreakIndex() >= 0) {
                int broken = formation.necklineBreakIndex();
                run.confirm(watch, StrategySignal.Type.EXIT, Direction.LONG, OrderIntent.PATTERN_EXIT,
                        run.closedAt[broken], run.close[broken], null);
            } else if (formation.discardedIndex() >= 0) {
                watch.end(Observation.State.DISCARDED, "Der Kurs hat beide Hochs überboten, die Gefahr ist vorbei.");
            } else if (formation.expiredIndex() >= 0) {
                watch.end(Observation.State.EXPIRED, "In " + settings.maxBarsAfter() + " Kerzen fiel der Kurs nicht unter das Tief dazwischen.");
            }
        }
    }

    // ── E5: thesis and deadlines ────────────────────────────────

    static final int EVENT_REFUTED = 1;
    static final int EVENT_DEADLINE = 2;
    static final int EVENT_HOLDING = 3;
    static final int EVENT_INTRADAY = 4;
    static final int EVENT_VALUATION = 5;

    static void thesisAndDeadline(Run run) {
        if (run.context.plan().isEmpty()) {
            run.findings.add(Finding.blocking(StrategyCodes.THESIS_REQUIRED, "Dafür braucht es einen Handelsplan mit Grund und Frist."));
            return;
        }
        TradePlan plan = run.context.plan().get();
        Instant now = run.context.asOf();
        PlanVersion version = plan.versionAt(now).orElse(null);
        if (version == null) return;
        Instant planStart = plan.versions().get(0).createdAt();
        LocalDate today = run.calendar.dayOf(now);
        Double last = run.n == 0 ? null : run.close[run.n - 1];

        // Manual refutation: the moment the user declared it.
        if (version.state() == ThesisState.REFUTED) {
            Instant since = version.createdAt();
            for (int v = plan.versions().size() - 1; v >= 0; v--) {
                PlanVersion earlier = plan.versions().get(v);
                if (earlier.createdAt().isAfter(now)) continue;
                if (earlier.state() != ThesisState.REFUTED) break;
                since = earlier.createdAt();
            }
            Run.Watch watch = event(run, EVENT_REFUTED, since)
                    .say("Du hast den Grund für den Kauf für widerlegt erklärt" + (version.reason().isBlank() ? "." : ": " + version.reason()));
            run.confirm(watch, StrategySignal.Type.EXIT, version.thesis().direction(), OrderIntent.THESIS_EXIT, since, last, null);
        }

        // Deadline of the thesis.
        LocalDate deadline = version.thesis().deadline();
        if (deadline != null) {
            Instant due = deadline.plusDays(1).atStartOfDay(run.calendar.zone()).toInstant();
            Run.Watch watch = event(run, EVENT_DEADLINE, planStart);
            watch.endsAt = due;
            if (!now.isBefore(due)) {
                watch.say("Die Frist deines Plans, der " + day(deadline) + ", ist vorbei.");
                run.confirm(watch, StrategySignal.Type.EXIT, version.thesis().direction(), OrderIntent.THESIS_EXIT, due, last, null);
            } else {
                watch.say("Dein Plan gilt bis zum " + day(deadline) + ", " + left(ChronoUnit.DAYS.between(today, deadline)) + ".");
            }
        }

        StrategyContext.Position position = run.context.position().orElse(null);
        if (position != null && position.entryTime() != null) {
            LocalDate entryDay = run.calendar.dayOf(position.entryTime());
            // Planned holding time, counted in trading days from the entry.
            int holding = version.thesis().maxHoldingDays();
            if (holding > 0) {
                LocalDate lastDay = run.calendar.plusTradingDays(entryDay, holding);
                Instant due = lastDay.atTime(run.calendar.sessionOpen(lastDay)).atZone(run.calendar.zone()).toInstant();
                Run.Watch watch = event(run, EVENT_HOLDING, position.entryTime());
                watch.endsAt = due;
                if (!now.isBefore(due)) {
                    watch.say("Die geplante Haltedauer von " + holding + " Handelstagen seit dem Kauf am " + day(entryDay) + " ist um.");
                    run.confirm(watch, StrategySignal.Type.EXIT, version.thesis().direction(), OrderIntent.TIME_EXIT, due, last, null);
                } else {
                    watch.say("Die geplante Haltedauer endet am " + day(lastDay) + ".");
                }
            }
            // Planned close before the end of the entry session.
            if (run.flag("intradayClose")) {
                Instant due = run.calendar.sessionEnd(entryDay).minus(Duration.ofMinutes(run.whole("closeMinutes")));
                Run.Watch watch = event(run, EVENT_INTRADAY, position.entryTime());
                watch.endsAt = due;
                if (!now.isBefore(due)) {
                    watch.say("Dein Plan verkauft am selben Tag, " + run.whole("closeMinutes") + " Minuten vor Handelsschluss.");
                    run.confirm(watch, StrategySignal.Type.EXIT, version.thesis().direction(), OrderIntent.TIME_EXIT, due, last, null);
                }
            }
        }

        // Valuation day of the chosen product.
        LocalDate valuation = version.productTerms().map(DerivativeTerms::valuationDate).orElse(null);
        if (valuation != null) {
            int notice = run.whole("noticeDays");
            Instant from = valuation.minusDays(notice).atStartOfDay(run.calendar.zone()).toInstant();
            Run.Watch watch = event(run, EVENT_VALUATION, planStart);
            watch.endsAt = from;
            if (!now.isBefore(from)) {
                long left = ChronoUnit.DAYS.between(today, valuation);
                boolean ended = left <= 0;
                watch.level("daysToValuation", left).say(ended
                        ? "Der letzte Tag des Scheins, der " + day(valuation) + ", ist erreicht."
                        : "Der Schein läuft am " + day(valuation) + " aus, " + left(left) + ". Vergleiche, was du jetzt bekommst und was er am Ende wert wäre.");
                run.confirm(watch, ended ? StrategySignal.Type.EXIT : StrategySignal.Type.WARNING, version.thesis().direction(),
                        OrderIntent.PRODUCT_TERMINATION, from, last, null);
            }
        }
    }

    private static String day(LocalDate day) {
        return DAY.format(day);
    }

    private static String left(long days) {
        return days == 1 ? "noch ein Tag" : "noch " + days + " Tage";
    }

    /** Each event of E5 is its own observation, told apart by the {@code event} parameter. */
    private static Run.Watch event(Run run, int event, Instant startedAt) {
        StrategySpec owner = run.spec.with("event", BigDecimal.valueOf(event));
        return run.watch(owner, startedAt, 0);
    }

    static boolean isExit(String strategyId) {
        return strategyId.startsWith("e") && !StrategyIds.E6_PRIORITY.equals(strategyId);
    }
}
