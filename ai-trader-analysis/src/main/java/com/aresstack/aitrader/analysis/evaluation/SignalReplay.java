package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.trading.history.RunProgress;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Replays an entry strategy with its exits bar by bar. At the close of each bar the rules see
 * the series cut at that moment and the plan as it stood then; what they decide is executed on
 * the next bar at the earliest. Long positions only, one at a time: a signal while capital is
 * bound is counted as skipped and never opens a second position on the same money.
 *
 * <p>The replay can stop and continue: everything up to the progress it is handed is frozen, so
 * bars or news that arrive later never change an earlier decision.
 */
final class SignalReplay {
    static final String CAPITAL_BOUND = "CAPITAL_BOUND";
    static final String SIGNAL_DISPLACED = "SIGNAL_DISPLACED";
    static final String LONG_ONLY = "LONG_ONLY";
    static final String NO_CAPITAL = "NO_CAPITAL_SET";
    private static final int MISSED_MOVE_BARS = 20;
    private static final String ENTRY_SLOT = "entry";

    /**
     * @param bars     signal bars with warm-up before {@code from}
     * @param daily    daily bars for higher-level filters; empty when the signal bars are daily
     * @param plan     plan with all its versions; the replay cuts it at each decision
     * @param from     first moment a bar may start to be traded; {@code null} for the whole series
     * @param until    newest moment the run may see
     * @param finish   whether the run ends here: an order still waiting then counts as not executed
     */
    record Input(RunSpec spec, Listing listing, BarSeries bars, Optional<BarSeries> daily, Optional<TradePlan> plan,
                 TradingCalendar calendar, Instant from, Instant until, boolean finish) {
    }

    record Output(List<SimulatedTrade> trades, RunProgress progress, boolean cancelled) {
    }

    private final StrategyAnalysis strategies;
    private final ReplayMarket market;

    SignalReplay(StrategyAnalysis strategies, ReplayMarket market) {
        this.strategies = strategies;
        this.market = market;
    }

    Output run(Input in, List<SimulatedTrade> frozen, RunProgress previous, BooleanSupplier cancelled) {
        Session session = new Session(in, frozen, previous);
        BarSeries known = in.bars().until(in.until());
        List<Candle> candles = known.closedCandles();
        boolean stopped = false;
        for (int i = 0; i < candles.size(); i++) {
            Instant close = ReplayMarket.closeTime(known, i);
            if (session.asOf != null && !close.isAfter(session.asOf)) continue;
            Candle bar = candles.get(i);
            if (in.from() != null && bar.time().isBefore(in.from())) continue;
            if (cancelled.getAsBoolean()) {
                stopped = true;
                break;
            }
            session.fill(bar);
            session.decide(known.until(close), close);
            session.asOf = close;
            session.benchmark(bar);
        }
        return new Output(session.trades(known, in.finish() && !stopped), session.progress(), stopped);
    }

    /** The mutable state of one pass over the bars. */
    private final class Session {
        private final Input in;
        private final String currency;
        private final List<SimulatedTrade> done = new ArrayList<>();
        private final Map<String, List<Observation>> observations = new LinkedHashMap<>();
        private final List<RunProgress.PendingOrder> pending = new ArrayList<>();
        private final Set<String> recorded = new LinkedHashSet<>();
        private final Map<String, Finding> findings = new LinkedHashMap<>();
        private TradeDraft open;
        private BigDecimal freeCapital;
        private BigDecimal benchmarkStart;
        private BigDecimal benchmark;
        private Instant asOf;
        private int sequence;

        Session(Input in, List<SimulatedTrade> frozen, RunProgress previous) {
            this.in = in;
            this.currency = in.listing().currency().isBlank() ? "EUR" : in.listing().currency();
            for (SimulatedTrade trade : frozen) {
                if (trade.outcome() == SimulatedTrade.Outcome.OPEN) open = TradeDraft.of(trade);
                else done.add(trade);
            }
            observations.putAll(previous.observations());
            pending.addAll(previous.pending());
            frozen.forEach(trade -> sequence = Math.max(sequence, number(trade.id())));
            pending.forEach(order -> sequence = Math.max(sequence, number(order.tradeId())));
            recorded.addAll(previous.recorded());
            previous.findings().forEach(finding -> findings.put(finding.code(), finding));
            asOf = previous.asOf();
            freeCapital = previous.asOf() != null ? previous.freeCapital()
                    : in.spec().initialCapital() == null ? null : in.spec().initialCapital().amount();
            if (in.spec().initialCapital() == null) {
                findings.put(NO_CAPITAL, Finding.info(NO_CAPITAL, "Ohne Anfangskapital rechnet der Lauf je Signal mit einem Stück."));
            }
        }

        private static int number(String tradeId) {
            return Integer.parseInt(tradeId.substring(1));
        }

        private String nextId() {
            return String.format("T%04d", ++sequence);
        }

        // ── Orders waiting for this bar ─────────────────────────

        void fill(Candle bar) {
            for (RunProgress.PendingOrder order : List.copyOf(pending)) {
                if (!pending.contains(order)) continue;
                if (order.side() == OrderDraft.Side.BUY) fillEntry(order, bar);
                else if (order.limit() == null) fillSale(order, bar);
                else fillLimit(order, bar);
            }
        }

        private void fillEntry(RunProgress.PendingOrder order, Candle bar) {
            pending.remove(order);
            TradeDraft draft = new TradeDraft(order.tradeId(), order.observation().isEmpty() ? null : new ObservationId(order.observation()),
                    in.plan().map(TradePlan::id).orElse(null));
            if (in.bars().gaps()) {
                draft.entries.add(new VirtualFill(order.tradeId() + "-E1", OrderDraft.Side.BUY, OrderIntent.ENTRY, VirtualFill.Certainty.INDETERMINATE,
                        null, null, null, null, List.of(Finding.warning(Finding.Codes.FILL_INDETERMINATE,
                        "Die Kursreihe hat bekannte Lücken: der Einstieg ist nicht belegt."))));
                done.add(draft.toTrade(in.bars(), asOf, currency));
                return;
            }
            VirtualFill probe = ReplayMarket.atOpen("", OrderDraft.Side.BUY, OrderIntent.ENTRY, BigDecimal.ONE, bar, in.spec().entry().priceKind(),
                    in.spec().slippagePercent(), null);
            BigDecimal quantity = BigDecimal.ONE;
            if (freeCapital != null) {
                quantity = freeCapital.divide(probe.price(), 0, RoundingMode.DOWN);
                // The fee must fit into the budget as well; a fee may step with the volume, so check again after each cut.
                while (quantity.signum() > 0) {
                    Optional<BigDecimal> fee = market.fee(in.listing(), OrderDraft.Side.BUY, false, quantity, probe.price(), bar.time())
                            .total().map(com.aresstack.aitrader.domain.trading.Money::amount);
                    if (quantity.multiply(probe.price()).add(fee.orElse(BigDecimal.ZERO)).compareTo(freeCapital) <= 0) break;
                    quantity = quantity.subtract(BigDecimal.ONE);
                }
            }
            if (quantity.signum() <= 0) {
                draft.note(Finding.info(CAPITAL_BOUND, "Das freie Kapital reicht für kein Stück zum Kurs " + probe.price().toPlainString() + "."));
                done.add(draft.toTrade(in.bars(), asOf, currency));
                return;
            }
            FeeQuote fee = market.fee(in.listing(), OrderDraft.Side.BUY, false, quantity, probe.price(), bar.time());
            draft.entries.add(ReplayMarket.atOpen(order.tradeId() + "-E1", OrderDraft.Side.BUY, OrderIntent.ENTRY, quantity, bar,
                    in.spec().entry().priceKind(), in.spec().slippagePercent(), fee));
            if (freeCapital != null) freeCapital = freeCapital.subtract(draft.stake());
            open = draft;
            // A buy order carries the target its signal fixed; it becomes a resting sale once the position exists.
            BigDecimal target = order.limit();
            if (target != null && target.compareTo(probe.price()) > 0) {
                pending.add(new RunProgress.PendingOrder(draft.id, OrderDraft.Side.SELL, OrderIntent.PROFIT_TARGET, quantity, target, bar.time(), order.observation()));
            }
        }

        private void fillSale(RunProgress.PendingOrder order, Candle bar) {
            if (open == null || !open.id.equals(order.tradeId())) {
                pending.remove(order);
                return;
            }
            pending.remove(order);
            BigDecimal quantity = order.quantity().min(open.openQuantity());
            if (quantity.signum() <= 0) return;
            VirtualFill probe = ReplayMarket.atOpen("", OrderDraft.Side.SELL, order.intent(), quantity, bar, in.spec().entry().priceKind(),
                    in.spec().slippagePercent(), null);
            FeeQuote fee = market.fee(in.listing(), OrderDraft.Side.SELL, false, quantity, probe.price(), bar.time());
            sold(ReplayMarket.atOpen(open.id + "-X" + (open.exits.size() + 1), OrderDraft.Side.SELL, order.intent(), quantity, bar,
                    in.spec().entry().priceKind(), in.spec().slippagePercent(), fee));
        }

        private void fillLimit(RunProgress.PendingOrder order, Candle bar) {
            if (open == null || !open.id.equals(order.tradeId())) {
                pending.remove(order);
                return;
            }
            BigDecimal quantity = order.quantity().min(open.openQuantity());
            ReplayMarket.LimitTouch touch = ReplayMarket.touch(bar, order.limit(), in.spec().entry().priceKind());
            if (touch == ReplayMarket.LimitTouch.NOT_REACHED || quantity.signum() <= 0) return;
            BigDecimal price = bar.open().max(order.limit());
            FeeQuote fee = market.fee(in.listing(), OrderDraft.Side.SELL, true, quantity, price, bar.time());
            if (touch == ReplayMarket.LimitTouch.PROVEN) {
                pending.remove(order);
                sold(new VirtualFill(open.id + "-X" + (open.exits.size() + 1), OrderDraft.Side.SELL, order.intent(), VirtualFill.Certainty.FILLED,
                        quantity, price, bar.time(), fee, List.of()));
                return;
            }
            if (open.limitUnproven()) return;
            // The bar's high lies above the limit, but no executable bid is proven: neither filled nor missed.
            open.exits.add(new VirtualFill(open.id + "-X" + (open.exits.size() + 1), OrderDraft.Side.SELL, order.intent(),
                    VirtualFill.Certainty.INDETERMINATE, quantity, null, null, fee, List.of(Finding.warning(Finding.Codes.FILL_INDETERMINATE,
                    "Kerzenhoch " + bar.high().toPlainString() + " über dem Limit " + order.limit().toPlainString()
                            + ", aber kein ausführbares Geldvolumen belegt. Weitergerechnet wird ohne Ausführung."))));
            Optional<BigDecimal> entryFees = TradeDraft.fees(open.entries);
            Optional<BigDecimal> exitFees = TradeDraft.fees(open.exits);
            Optional<BigDecimal> limitFee = fee.total().map(com.aresstack.aitrader.domain.trading.Money::amount);
            if (entryFees.isPresent() && exitFees.isPresent() && limitFee.isPresent()) {
                open.favourable = open.gross().add(quantity.multiply(order.limit())).subtract(entryFees.get()).subtract(exitFees.get()).subtract(limitFee.get());
            }
        }

        private void sold(VirtualFill fill) {
            open.exits.add(fill);
            if (freeCapital != null) {
                freeCapital = freeCapital.add(fill.quantity().multiply(fill.price()))
                        .subtract(fill.fee() == null ? BigDecimal.ZERO : fill.fee().total().map(com.aresstack.aitrader.domain.trading.Money::amount).orElse(BigDecimal.ZERO));
            }
            if (open.closed()) {
                TradeDraft closed = open;
                pending.removeIf(order -> order.tradeId().equals(closed.id));
                done.add(closed.toTrade(in.bars(), fill.time(), currency));
                open = null;
            }
        }

        // ── Decisions at the close of a bar ─────────────────────

        void decide(BarSeries known, Instant close) {
            Optional<TradePlan> plan = in.plan().flatMap(full -> cut(full, close));
            Optional<BarSeries> daily = in.daily().map(series -> series.until(close));
            decideEntry(known, daily, plan, close);
            if (open != null && pending.stream().noneMatch(order -> order.side() == OrderDraft.Side.SELL && order.limit() == null)) {
                decideExit(known, daily, plan, close);
            }
        }

        private void decideEntry(BarSeries known, Optional<BarSeries> daily, Optional<TradePlan> plan, Instant close) {
            StrategySpec spec = in.spec().entry();
            StrategyEvaluation evaluation = strategies.evaluate(spec, new StrategyContext(known, daily, plan, Optional.empty(),
                    observations.getOrDefault(ENTRY_SLOT, List.of()), in.calendar(), close));
            observations.put(ENTRY_SLOT, evaluation.observations());
            evaluation.findings().stream().filter(Finding::blocks).forEach(finding -> findings.putIfAbsent(finding.code(), finding));
            for (StrategySignal signal : evaluation.signals()) {
                if (signal.type() != StrategySignal.Type.ENTRY || !recorded.add(signal.observation().value())) continue;
                Finding refusal = refusal(signal, plan, close);
                if (refusal == null) {
                    String id = nextId();
                    pending.add(new RunProgress.PendingOrder(id, OrderDraft.Side.BUY, OrderIntent.ENTRY, null, signal.target(), close, signal.observation().value()));
                    continue;
                }
                TradeDraft skipped = new TradeDraft(nextId(), signal.observation(), plan.map(TradePlan::id).orElse(null));
                skipped.note(refusal);
                done.add(withMissedMove(skipped.toTrade(in.bars(), close, currency), close, signal.referencePrice()));
            }
            for (Observation observation : evaluation.observations()) {
                boolean ended = observation.state() == Observation.State.EXPIRED || observation.state() == Observation.State.DISCARDED;
                if (!ended || !recorded.add(observation.id().value())) continue;
                TradeDraft missed = new TradeDraft(nextId(), observation.id(), plan.map(TradePlan::id).orElse(null));
                missed.note(Finding.info("SIGNAL_NOT_CONFIRMED", observation.state() == Observation.State.EXPIRED
                        ? "Beobachtung ohne Bestätigung abgelaufen." : "Beobachtung verworfen."));
                done.add(withMissedMove(missed.toTrade(in.bars(), close, currency), close, null));
            }
        }

        /** Why a confirmed entry signal opens no position; {@code null} when it may. */
        private Finding refusal(StrategySignal signal, Optional<TradePlan> plan, Instant close) {
            if (signal.direction() == Direction.SHORT) {
                return Finding.info(LONG_ONLY, "Die Simulation handelt nur Long-Positionen; das Short-Signal wurde nicht ausgeführt.");
            }
            if (open != null || pending.stream().anyMatch(order -> order.side() == OrderDraft.Side.BUY)) {
                return Finding.info(CAPITAL_BOUND, "Signal während einer offenen Position: das Kapital ist gebunden, kein zweiter Einstieg.");
            }
            Optional<PlanVersion> version = plan.map(TradePlan::current);
            if (version.isPresent() && version.get().state() != ThesisState.ACTIVE) {
                return Finding.info(Finding.Codes.THESIS_REFUTED, "These zum Signalzeitpunkt " + version.get().state().label() + ": kein Einstieg.");
            }
            if (version.isPresent() && version.get().thesis().deadline() != null
                    && in.calendar().dayOf(close).isAfter(version.get().thesis().deadline())) {
                return Finding.info(Finding.Codes.DEADLINE_PASSED, "Frist der These abgelaufen: kein Einstieg.");
            }
            return null;
        }

        private void decideExit(BarSeries known, Optional<BarSeries> daily, Optional<TradePlan> plan, Instant close) {
            StrategyContext.Position position = new StrategyContext.Position(open.entryTime(), open.averageEntry(), open.openQuantity(), open.stake());
            StrategySignal chosen = null;
            List<StrategySignal> others = new ArrayList<>();
            List<StrategySpec> exits = in.spec().exits();
            for (int k = 0; k < exits.size(); k++) {
                String slot = "exit" + k + ':' + open.id;
                StrategyEvaluation evaluation = strategies.evaluate(exits.get(k), new StrategyContext(known, daily, plan, Optional.of(position),
                        observations.getOrDefault(slot, List.of()), in.calendar(), close));
                observations.put(slot, evaluation.observations());
                for (StrategySignal signal : evaluation.signals()) {
                    if (!recorded.add(open.id + '/' + signal.observation().value())) continue;
                    if (signal.type() == StrategySignal.Type.WARNING || signal.intent() == null || !signal.intent().sells()) {
                        open.note(Finding.info("EXIT_WARNING", signal.strategyId() + ": Warnung ohne Verkauf."));
                    } else if (chosen == null || signal.intent().priority() < chosen.intent().priority()) {
                        if (chosen != null) others.add(chosen);
                        chosen = signal;
                    } else {
                        others.add(signal);
                    }
                }
            }
            if (chosen == null) return;
            for (StrategySignal other : others) {
                open.note(Finding.info(SIGNAL_DISPLACED, other.intent().label() + " (" + other.strategyId() + ") tritt hinter "
                        + chosen.intent().label() + " zurück: höchstens eine Verkaufsabsicht für dieselben Stücke."));
            }
            BigDecimal quantity = open.openQuantity();
            if (chosen.intent() == OrderIntent.PARTIAL_PROFIT && !open.partialTaken()) {
                BigDecimal half = quantity.divide(BigDecimal.valueOf(2), 0, RoundingMode.DOWN);
                if (half.signum() > 0) quantity = half;
            }
            pending.add(new RunProgress.PendingOrder(open.id, OrderDraft.Side.SELL, chosen.intent(), quantity, null, close, chosen.observation().value()));
        }

        /** The plan as it was known at a moment: later versions and their news do not exist yet. */
        private Optional<TradePlan> cut(TradePlan plan, Instant at) {
            List<PlanVersion> versions = plan.versions().stream().filter(version -> !version.createdAt().isAfter(at)).toList();
            return versions.isEmpty() ? Optional.empty()
                    : Optional.of(new TradePlan(plan.id(), plan.underlying(), plan.underlyingInstrument(), plan.mode(), plan.openedFrom(), versions));
        }

        /** The move a skipped signal would have had: highest high of the following bars against the price at the skip. */
        private SimulatedTrade withMissedMove(SimulatedTrade trade, Instant from, BigDecimal reference) {
            BigDecimal start = reference;
            BigDecimal high = null;
            int seen = 0;
            for (Candle candle : in.bars().until(in.until()).closedCandles()) {
                if (candle.time().isBefore(from)) {
                    if (reference == null) start = candle.close();
                    continue;
                }
                if (seen++ >= MISSED_MOVE_BARS) break;
                high = high == null ? candle.high() : high.max(candle.high());
            }
            Optional<BigDecimal> missed = high == null || start == null || start.signum() <= 0 ? Optional.empty()
                    : Optional.of(ReplayMarket.percent(high, start));
            return new SimulatedTrade(trade.id(), trade.observation(), trade.planId(), trade.outcome(), trade.entries(), trade.exits(),
                    trade.result(), trade.conservative(), trade.favourable(), trade.maxAdversePercent(), trade.maxFavourablePercent(),
                    missed, trade.findings());
        }

        // ── Results ─────────────────────────────────────────────

        void benchmark(Candle bar) {
            if (!"buy-and-hold".equals(in.spec().benchmark()) || in.spec().initialCapital() == null) return;
            if (benchmarkStart == null) benchmarkStart = firstOpen();
            if (benchmarkStart == null || benchmarkStart.signum() <= 0) return;
            BigDecimal capital = in.spec().initialCapital().amount();
            benchmark = capital.multiply(bar.close()).divide(benchmarkStart, 2, RoundingMode.HALF_UP).subtract(capital);
        }

        private BigDecimal firstOpen() {
            for (Candle candle : in.bars().closedCandles()) {
                if (in.from() == null || !candle.time().isBefore(in.from())) return candle.open();
            }
            return null;
        }

        List<SimulatedTrade> trades(BarSeries known, boolean finished) {
            List<SimulatedTrade> all = new ArrayList<>(done);
            if (open != null) all.add(open.toTrade(known, asOf, currency));
            if (finished) {
                // An entry that found no later bar was never executed; it stays visible as a skipped signal.
                for (RunProgress.PendingOrder order : List.copyOf(pending)) {
                    if (order.side() != OrderDraft.Side.BUY) continue;
                    pending.remove(order);
                    TradeDraft unfilled = new TradeDraft(order.tradeId(), order.observation().isEmpty() ? null : new ObservationId(order.observation()),
                            in.plan().map(TradePlan::id).orElse(null));
                    unfilled.note(Finding.info(ReplayMarket.NO_FOLLOWING_PRICE, "Nach der Bestätigung liegt bis zum Ende des Laufs kein Kurs vor: kein Einstieg."));
                    all.add(unfilled.toTrade(known, asOf, currency));
                }
            }
            all.sort(java.util.Comparator.comparing(SimulatedTrade::id));
            return all;
        }

        RunProgress progress() {
            return new RunProgress(asOf, freeCapital, observations, pending, new ArrayList<>(recorded), new ArrayList<>(findings.values()), benchmark);
        }
    }
}
