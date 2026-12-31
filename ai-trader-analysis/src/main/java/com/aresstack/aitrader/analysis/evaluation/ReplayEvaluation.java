package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.export.CsvTable;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.history.Evaluation;
import com.aresstack.aitrader.application.trading.history.RunProgress;
import com.aresstack.aitrader.application.trading.history.RunStore;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.plan.TradePlans;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.RunId;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.ShadowPosition;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runs replays, counterfactuals of the real history and the virtual parallel portfolio, and keeps
 * what they decided. A run's id follows from its spec alone: the same spec finds the stored run
 * with its frozen decisions, any changed parameter is a new run. A shadow run is the one kind
 * that grows: starting it again processes only the bars that closed since, and nothing before.
 *
 * <p>No call here reaches a broker order function; fills exist only as {@link VirtualFill}.
 */
final class ReplayEvaluation implements Evaluation {
    static final String RUN_FAILED = "RUN_FAILED";
    static final String LISTING_UNKNOWN = "LISTING_UNKNOWN";
    static final String PRODUCT_UNCLEAR = "PRODUCT_UNCLEAR";
    /** An index is traded as if a point were a euro. */
    static final String POINTS_AS_MONEY = "POINTS_AS_MONEY";
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    /** Bars before the first tradable one, so indicators are warm when the period starts. */
    private static final int WARM_UP_DAYS = 400;

    private final TradingEnvironment environment;
    private final RunStore store;
    private final ReplayMarket market;
    private final ProductLife life;
    private final DerivativeAnalysis derivatives;
    private final StrategyAnalysis strategies;
    private final TradePlans plans;
    private final TradeHistory history;
    private final Set<String> cancelled = ConcurrentHashMap.newKeySet();

    ReplayEvaluation(TradingEnvironment environment, RunStore store, TradingData data, CostPlanning costs,
                     DerivativeAnalysis derivatives, StrategyAnalysis strategies, TradePlans plans, TradeHistory history, CurrencyRates rates) {
        this.environment = environment;
        this.store = store;
        this.market = new ReplayMarket(data, costs, derivatives, rates, environment.clock());
        this.life = new ProductLife(market, derivatives);
        this.derivatives = derivatives;
        this.strategies = strategies;
        this.plans = plans;
        this.history = history;
    }

    // ── Runs ────────────────────────────────────────────────────

    /** The id every equal spec gets and no different one. */
    static RunId idOf(RunSpec spec) {
        StringBuilder text = new StringBuilder();
        text.append(spec.kind()).append('|').append(spec.question()).append('|').append(spec.variant()).append('|').append(spec.listingId());
        text.append('|').append(canonical(spec.entry()));
        spec.exits().forEach(exit -> text.append('|').append(canonical(exit)));
        text.append('|').append(spec.trainFrom()).append('|').append(spec.trainTo()).append('|').append(spec.testFrom()).append('|').append(spec.testTo());
        text.append('|').append(spec.initialCapital() == null ? "" : spec.initialCapital().amount().stripTrailingZeros().toPlainString()
                + spec.initialCapital().currency());
        text.append('|').append(spec.benchmark()).append('|')
                .append(spec.slippagePercent() == null ? "" : spec.slippagePercent().stripTrailingZeros().toPlainString());
        text.append('|').append(spec.feeProfile()).append('|').append(spec.modelVersion()).append('|').append(spec.sizeRule());
        return new RunId("R-" + PositionGrouping.sha(text.toString()).substring(0, 16));
    }

    private static String canonical(StrategySpec spec) {
        if (spec == null) return "-";
        StringBuilder text = new StringBuilder(spec.strategyId()).append('@').append(spec.ruleVersion()).append('/')
                .append(spec.signalInterval()).append('/').append(spec.priceKind());
        spec.parameters().forEach((key, value) -> text.append('/').append(key).append('=').append(value.stripTrailingZeros().toPlainString()));
        return text.toString();
    }

    /** The run as it is stored: what its rules take from the settings of the application is written into it. */
    private RunSpec fixed(RunSpec spec) {
        return new RunSpec(spec.kind(), spec.question(), spec.variant(), spec.listingId(), spec.entry() == null ? null : strategies.fixed(spec.entry()),
                spec.exits().stream().map(strategies::fixed).toList(), spec.trainFrom(), spec.trainTo(), spec.testFrom(), spec.testTo(),
                spec.initialCapital(), spec.benchmark(), spec.slippagePercent(), spec.feeProfile(), spec.modelVersion(), spec.sizeRule());
    }

    @Override public SimulationRun start(RunSpec wanted) {
        RunSpec spec = fixed(wanted);
        RunId id = idOf(spec);
        Optional<SimulationRun> stored = run(id);
        boolean continues = stored.isPresent() && spec.kind() == RunSpec.Kind.LIVE_SHADOW && stored.get().state() != SimulationRun.State.CANCELLED
                && stored.get().state() != SimulationRun.State.FAILED;
        if (stored.isPresent() && !continues && !lackedRates(stored.get())) return stored.get();
        Instant now = environment.clock().instant();
        SimulationRun running = new SimulationRun(id, spec, stored.map(SimulationRun::createdAt).orElse(now),
                continues ? stored.get().dataAsOf() : null, SimulationRun.State.RUNNING, TradingContracts.VERSION);
        List<SimulatedTrade> frozen = continues ? store.trades(id) : List.of();
        RunProgress previous = continues ? store.progress(id).orElse(RunProgress.empty()) : RunProgress.empty();
        store.save(running, frozen, previous);
        cancelled.remove(id.value());
        environment.worker().execute(() -> execute(running, frozen, previous));
        return run(id).orElse(running);
    }

    /**
     * Whether a finished run could not convert its amounts when it was calculated: it says so, or its results are in
     * another currency than its capital. Such a run is no answer to its question and is calculated again on request.
     */
    private boolean lackedRates(SimulationRun run) {
        if (run.spec().kind() == RunSpec.Kind.LIVE_SHADOW || run.state() == SimulationRun.State.RUNNING || run.state() == SimulationRun.State.CANCELLED) return false;
        if (store.progress(run.id()).filter(progress -> Finding.contains(progress.findings(), Finding.Codes.FX_MISSING)).isPresent()) return true;
        String account = run.spec().initialCapital() == null ? "" : run.spec().initialCapital().currency();
        return store.trades(run.id()).stream().anyMatch(trade -> Finding.contains(trade.findings(), Finding.Codes.FX_MISSING)
                || !account.isEmpty() && trade.result().filter(result -> !result.currency().equals(account)).isPresent());
    }

    private void execute(SimulationRun running, List<SimulatedTrade> frozen, RunProgress previous) {
        RunSpec spec = running.spec();
        try {
            if (spec.entry() != null) signals(running, frozen, previous);
            else variants(running);
        } catch (Books.RateMissing missing) {
            // A run that goes on later waits for its exchange rate; what it had decided is stored and stays.
            if (previous.asOf() == null) fail(running, frozen, previous, Finding.blocking(Finding.Codes.FX_MISSING, missing.getMessage()));
        } catch (RuntimeException failure) {
            String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            fail(running, frozen, previous, Finding.blocking(RUN_FAILED, "Der Lauf ist abgebrochen: " + message));
        }
    }

    private void fail(SimulationRun running, List<SimulatedTrade> trades, RunProgress previous, Finding reason) {
        List<Finding> findings = new ArrayList<>(previous.findings());
        findings.add(reason);
        store.save(new SimulationRun(running.id(), running.spec(), running.createdAt(), running.dataAsOf(), SimulationRun.State.FAILED,
                running.contractVersion()), trades, new RunProgress(previous.asOf(), previous.freeCapital(), previous.observations(),
                previous.pending(), previous.recorded(), findings, previous.benchmark()));
    }

    /** A strategy replay or the next stretch of a shadow run. */
    private void signals(SimulationRun running, List<SimulatedTrade> frozen, RunProgress previous) {
        RunSpec spec = running.spec();
        List<Finding> invalid = new ArrayList<>(strategies.validate(spec.entry()));
        spec.exits().forEach(exit -> invalid.addAll(strategies.validate(exit)));
        Optional<Finding> blocking = invalid.stream().filter(Finding::blocks).findFirst();
        if (blocking.isPresent()) {
            fail(running, frozen, previous, blocking.get());
            return;
        }
        Optional<TradePlan> plan = plan(spec);
        List<InstrumentRef> hints = new ArrayList<>();
        plan.ifPresent(found -> {
            hints.add(found.underlyingInstrument());
            found.current().product().ifPresent(hints::add);
        });
        Optional<Listing> listing = market.listing(spec.listingId(), hints);
        if (listing.isEmpty()) {
            fail(running, frozen, previous, Finding.blocking(LISTING_UNKNOWN, "Notierung \"" + spec.listingId() + "\" ist nicht bekannt."));
            return;
        }
        Instant now = environment.clock().instant();
        Instant from = spec.testFrom() != null ? spec.testFrom() : spec.trainFrom();
        Instant until = spec.testTo() != null && spec.testTo().isBefore(now) ? spec.testTo() : now;
        LocalDate loadFrom = (from == null ? now.minus(Duration.ofDays(3 * 365L)) : from).atZone(ZONE).toLocalDate().minusDays(WARM_UP_DAYS);
        AggregationPeriod interval = spec.entry().signalInterval();
        BarSeries bars = market.bars(listing.get(), loadFrom, interval);
        Optional<BarSeries> daily = interval == AggregationPeriod.ONE_DAY ? Optional.empty()
                : Optional.of(market.bars(listing.get(), loadFrom, AggregationPeriod.ONE_DAY));
        boolean shadow = spec.kind() == RunSpec.Kind.LIVE_SHADOW;
        Optional<SignalReplay.Execution> execution;
        try {
            execution = execution(spec, plan, listing.get(), loadFrom, interval);
        } catch (IllegalStateException unclear) {
            fail(running, frozen, previous, Finding.blocking(PRODUCT_UNCLEAR, unclear.getMessage()));
            return;
        }
        SignalReplay.Accounting accounting = accounting(spec, bars, from, until, execution, previous);
        SignalReplay.Output output = new SignalReplay(strategies, market, life).run(new SignalReplay.Input(spec, listing.get(), bars, daily, plan,
                market.calendar(listing.get()), from, until, !shadow, execution, accounting), frozen, previous, () -> cancelled.contains(running.id().value()));
        RunProgress progress = output.progress();
        if (bars.isEmpty()) {
            List<Finding> findings = new ArrayList<>(progress.findings());
            if (!Finding.contains(findings, Finding.Codes.DATA_MISSING)) {
                findings.add(Finding.warning(Finding.Codes.DATA_MISSING, "Für die Notierung liegen keine Kerzen vor."));
            }
            progress = new RunProgress(progress.asOf(), progress.freeCapital(), progress.observations(), progress.pending(), progress.recorded(),
                    findings, progress.benchmark());
        }
        // A shadow run stays open for the next bars; every other run is final with its last bar.
        SimulationRun.State state = output.cancelled() ? SimulationRun.State.CANCELLED
                : shadow ? SimulationRun.State.RUNNING : SimulationRun.State.FINISHED;
        store.save(new SimulationRun(running.id(), spec, running.createdAt(), progress.asOf() == null ? until : progress.asOf(), state,
                running.contractVersion()), output.trades(), progress);
    }

    /**
     * The currency a run counts in: that of its capital, with every purchase and sale converted at the exchange rate of
     * its day. Without those rates it counts in the currency of the prices and says so. A run that goes on keeps the
     * currency it began with.
     */
    private SignalReplay.Accounting accounting(RunSpec spec, BarSeries bars, Instant from, Instant until, Optional<SignalReplay.Execution> execution,
                                               RunProgress previous) {
        CurrencyRates rates = market.rates();
        Listing traded = execution.map(SignalReplay.Execution::listing).orElse(bars.listing());
        String prices = ReplayMarket.currency(traded);
        String account = spec.initialCapital() != null ? spec.initialCapital().currency()
                : CurrencyUnit.of(prices).map(CurrencyUnit::currency).orElse(prices);
        List<LocalDate> days = bars.until(until).closedCandles().stream().map(Candle::time).filter(time -> from == null || !time.isBefore(from))
                .map(Books::day).toList();
        LocalDate first = days.isEmpty() ? Books.day(until) : days.get(0);
        LocalDate last = days.isEmpty() ? first : days.get(days.size() - 1);
        boolean same = CurrencyUnit.same(prices, account);
        boolean converts = previous.asOf() != null ? Finding.contains(previous.findings(), CurrencyNotes.CONVERTED)
                : !same && Books.possible(rates, prices, account, first, last);
        if (!same && !converts) {
            return new SignalReplay.Accounting(Books.plain(prices), Books.plain(ReplayMarket.currency(bars.listing())), CurrencyNotes.missing(
                    "Gerechnet wird in " + prices + " statt in " + account + ", auch mit dem Anfangskapital. " + rates.missing(prices, account)));
        }
        String signals = ReplayMarket.currency(bars.listing());
        boolean compares = !CurrencyUnit.same(signals, account) && Books.possible(rates, signals, account, first, last);
        Finding note = !same ? Finding.info(CurrencyNotes.CONVERTED, "Gehandelt wird in " + prices + ", gerechnet in " + account
                + ": jeder Kauf und jeder Verkauf mit dem Wechselkurs seines Tages.")
                : CurrencyUnit.of(traded.currency()).isEmpty() && !traded.currency().isBlank() ? Finding.info(POINTS_AS_MONEY,
                "Die Notierung hat keine Währung: ein Punkt zählt wie ein Euro.") : null;
        return new SignalReplay.Accounting(new Books(rates, prices, account, market.foreign(traded, account)),
                compares ? new Books(rates, signals, account, "") : Books.plain(signals), note);
    }

    /**
     * Where a run's orders fill when its signals come from another listing: the listing named in
     * the variant ("product=…"), otherwise the product of the run's plan. A plan whose versions
     * name different products decides nothing; the variant has to.
     */
    private Optional<SignalReplay.Execution> execution(RunSpec spec, Optional<TradePlan> plan, Listing signals, LocalDate loadFrom,
                                                       AggregationPeriod interval) {
        boolean fromPlan = HistoryVariants.option(spec.variant(), "product").isEmpty();
        return product(spec, plan, signals).map(product -> {
            InstrumentRef reference = new InstrumentRef(product.instrumentId(), "", "", "");
            // Terms a plan version froze apply from the moment that version was written; before that, and without a plan,
            // the master data page as it reads today.
            List<SignalReplay.FrozenTerms> frozen = plan.map(found -> found.versions().stream()
                    .filter(version -> version.productTerms().isPresent() && version.product().map(ReplayEvaluation::key).filter(key ->
                            key.equals(product.instrumentId())).isPresent())
                    .map(version -> new SignalReplay.FrozenTerms(version.createdAt(), version.productTerms().get())).toList()).orElse(List.of());
            Optional<DerivativeTerms> terms = life.terms(reference);
            boolean confirmed = false;
            try {
                UnderlyingLink link = market.data().underlying(reference);
                confirmed = link.resolution() == UnderlyingLink.Resolution.UNIQUE
                        && link.candidates().get(0).instrument().instrumentId().equals(signals.instrumentId());
            } catch (RuntimeException unavailable) {
                // unconfirmed
            }
            return new SignalReplay.Execution(product, market.bars(product, loadFrom, interval),
                    interval == AggregationPeriod.ONE_DAY ? Optional.empty() : Optional.of(market.bars(product, loadFrom, AggregationPeriod.ONE_DAY)),
                    fromPlan, terms, frozen, confirmed);
        });
    }

    /** The product listing a run trades instead of its signal listing; empty when it trades the signal listing itself. */
    private Optional<Listing> product(RunSpec spec, Optional<TradePlan> plan, Listing signals) {
        Optional<String> named = HistoryVariants.option(spec.variant(), "product");
        Listing product;
        if (named.isPresent()) {
            List<InstrumentRef> hints = new ArrayList<>();
            plan.ifPresent(found -> found.versions().forEach(version -> version.product().ifPresent(hints::add)));
            product = market.listing(named.get(), hints)
                    .orElseThrow(() -> new IllegalStateException("Notierung des Produkts \"" + named.get() + "\" ist nicht bekannt."));
        } else {
            List<InstrumentRef> chosen = plan.map(found -> found.versions().stream().flatMap(version -> version.product().stream()).toList()).orElse(List.of());
            if (chosen.isEmpty()) return Optional.empty();
            InstrumentRef first = chosen.get(0);
            if (chosen.stream().anyMatch(other -> !key(other).equals(key(first)))) {
                throw new IllegalStateException("Der Handelsplan nennt in seinen Fassungen verschiedene Produkte; die Variante muss eines nennen (product=…).");
            }
            List<Listing> listings = market.listings(first);
            if (listings.isEmpty()) throw new IllegalStateException("Für das Produkt des Handelsplans (" + key(first) + ") ist keine Notierung bekannt.");
            product = listings.get(0);
        }
        return product.id().equals(signals.id()) ? Optional.empty() : Optional.of(product);
    }

    private static String key(InstrumentRef instrument) {
        return !instrument.instrumentId().isEmpty() ? instrument.instrumentId() : !instrument.isin().isEmpty() ? instrument.isin() : instrument.wkn();
    }

    /** The real positions under another size rule or exit. */
    private void variants(SimulationRun running) {
        RunSpec spec = running.spec();
        Instant now = environment.clock().instant();
        Instant until = spec.testTo() != null && spec.testTo().isBefore(now) ? spec.testTo() : now;
        Instant from = spec.testFrom() != null ? spec.testFrom() : spec.trainFrom();
        HistoryVariants variants = new HistoryVariants(market, strategies, derivatives);
        Optional<String> planFilter = HistoryVariants.option(spec.variant(), "plan");
        List<SimulatedTrade> trades = new ArrayList<>();
        for (PositionGroup group : history.groups()) {
            if (cancelled.contains(running.id().value())) break;
            Instant opened = PositionGrouping.dayStart(group.legs().get(0).trade());
            if ((from != null && opened.isBefore(from)) || opened.isAfter(until)) continue;
            if (planFilter.isPresent() && !group.planId().map(PlanId::value).equals(planFilter)) continue;
            if (!spec.listingId().isBlank() && market.listings(group.instrument()).stream()
                    .noneMatch(listing -> listing.id().value().equals(spec.listingId()))) continue;
            trades.add(variants.trade(String.format("T%04d", trades.size() + 1), group, spec, until));
        }
        boolean stopped = cancelled.contains(running.id().value());
        store.save(new SimulationRun(running.id(), spec, running.createdAt(), until,
                stopped ? SimulationRun.State.CANCELLED : SimulationRun.State.FINISHED, running.contractVersion()), trades,
                new RunProgress(until, null, null, null, null, variants.effect().map(List::of).orElse(List.of()), null));
    }

    /** The plan a run belongs to: named in the variant ("plan=…"), otherwise the only plan on the listing's instrument. */
    private Optional<TradePlan> plan(RunSpec spec) {
        Optional<String> named = HistoryVariants.option(spec.variant(), "plan");
        if (named.isPresent()) return plans.plan(new PlanId(named.get()));
        List<TradePlan> matching = plans.plans().stream().filter(plan -> !plan.underlyingInstrument().instrumentId().isEmpty()
                && spec.listingId().startsWith(plan.underlyingInstrument().instrumentId() + '.')).toList();
        return matching.size() == 1 ? Optional.of(matching.get(0)) : Optional.empty();
    }

    @Override public void cancel(RunId run) {
        cancelled.add(run.value());
        // A shadow run rests between two stretches; cancelling it then ends it for good.
        run(run).filter(found -> found.state() == SimulationRun.State.RUNNING).ifPresent(found -> store.save(
                new SimulationRun(found.id(), found.spec(), found.createdAt(), found.dataAsOf(), SimulationRun.State.CANCELLED, found.contractVersion()),
                store.trades(run), store.progress(run).orElse(RunProgress.empty())));
    }

    @Override public List<SimulationRun> runs() {
        return store.runs();
    }

    @Override public Optional<SimulationRun> run(RunId run) {
        return store.runs().stream().filter(found -> found.id().equals(run)).findFirst();
    }

    @Override public List<SimulatedTrade> trades(RunId run) {
        return store.trades(run);
    }

    // ── Figures ─────────────────────────────────────────────────

    @Override public PerformanceReport report(RunId id) {
        SimulationRun run = run(id).orElseThrow(() -> new IllegalArgumentException("Unbekannter Lauf: " + id));
        RunProgress progress = store.progress(id).orElse(RunProgress.empty());
        List<SimulatedTrade> trades = store.trades(id);
        // A run without exchange rates counts in the currency of its prices; its results say so.
        String currency = trades.stream().flatMap(trade -> trade.result().stream()).map(Money::currency).findFirst()
                .orElseGet(() -> run.spec().initialCapital() != null ? run.spec().initialCapital().currency() : "EUR");
        List<PerformanceMetrics.Position> positions = new ArrayList<>();
        List<Finding> findings = new ArrayList<>(progress.findings());
        int skipped = 0;
        int open = 0;
        int indeterminate = 0;
        for (SimulatedTrade trade : trades) {
            switch (trade.outcome()) {
                case NO_ENTRY -> skipped++;
                case OPEN -> open++;
                case INDETERMINATE -> indeterminate++;
                default -> positions.add(position(run, trade, currency));
            }
        }
        ProductLife.summary(trades, currency).ifPresent(findings::add);
        if (open > 0) findings.add(Finding.info(PerformanceMetrics.NOT_COUNTED, open + " offene Positionen sind nicht enthalten."));
        if (indeterminate > 0) {
            findings.add(Finding.warning(Finding.Codes.FILL_INDETERMINATE, indeterminate
                    + " Positionen ohne belegtes Ergebnis (Ausführung unbestimmt oder Gebühr unbekannt) sind nicht enthalten; ihre Spannen stehen an der Position."));
        }
        if (run.state() != SimulationRun.State.FINISHED && run.spec().kind() != RunSpec.Kind.LIVE_SHADOW) {
            findings.add(Finding.warning(RUN_FAILED, switch (run.state()) {
                case CANCELLED -> "Der Rücktest wurde abgebrochen, die Zahlen sind unvollständig.";
                case FAILED -> "Der Rücktest ist gescheitert, die Zahlen sind unvollständig.";
                default -> "Der Rücktest läuft noch.";
            }));
        }
        Optional<Money> benchmark = Optional.ofNullable(progress.benchmark()).map(amount -> new Money(amount, currency));
        return PerformanceMetrics.report(PerformanceReport.Origin.SIMULATED, Optional.of(id), currency, positions, skipped, benchmark, findings);
    }

    private PerformanceMetrics.Position position(SimulationRun run, SimulatedTrade trade, String currency) {
        Instant opened = trade.entries().stream().map(VirtualFill::time).filter(java.util.Objects::nonNull).findFirst().orElse(run.createdAt());
        Instant closed = opened;
        for (VirtualFill exit : trade.exits()) {
            if (exit.time() != null && exit.time().isAfter(closed)) closed = exit.time();
        }
        BigDecimal stake = null;
        Optional<BigDecimal> costs = Optional.empty();
        try {
            Books books = books(trade, currency);
            stake = books.stake(trade.entries());
            costs = books.fees(trade.entries()).flatMap(in -> books.fees(trade.exits()).map(in::add));
        } catch (Books.RateMissing missing) {
            // The result was booked when it was calculated; only what the figures add to it is not known at the moment.
        }
        String key = trade.planId().map(PlanId::value).orElse(run.spec().listingId().isBlank() ? trade.id() : run.spec().listingId());
        return new PerformanceMetrics.Position(key, opened, closed, stake, trade.result().orElseThrow().amount(), costs);
    }

    /** The books a stored position was counted in: its fees are in the currency of its prices, its result in that of the account. */
    private Books books(SimulatedTrade trade, String account) {
        String prices = trade.entries().stream().flatMap(fill -> fill.fee() == null ? java.util.stream.Stream.empty() : fill.fee().total().stream())
                .map(Money::currency).findFirst().orElse(account);
        return new Books(market.rates(), prices, account, "");
    }

    @Override public List<PerformanceReport> compare(List<RunId> runs) {
        return runs.stream().filter(id -> run(id).isPresent()).map(this::report).toList();
    }

    @Override public CsvTable export(RunId id) {
        SimulationRun run = run(id).orElseThrow(() -> new IllegalArgumentException("Unbekannter Lauf: " + id));
        RunSpec spec = run.spec();
        List<String> headers = List.of("Lauf", "Art", "Frage", "Variante", "Notierung", "Position", "Beobachtung", "Plan", "Ausgang",
                "Seite", "Absicht", "Ausführung", "Stück", "Kurs", "Zeit", "Gebühr", "Gebührenstatus", "Tarifversion", "Ergebnis",
                "Vorsichtig", "Günstig", "MAE %", "MFE %", "Entgangen %", "Einstiegsstrategie", "Regelversion", "Parameterversion",
                "Ausstiegsstrategien", "Größenregel", "Slippage %", "Gebührenprofil", "Modellversion", "Vertragsversion", "Datenstand", "Befunde",
                "Währung der Gebühr", "Währung des Ergebnisses");
        List<String> runColumns = List.of(id.value(), spec.kind().name(), spec.question() == null ? "" : spec.question().name(), spec.variant(),
                spec.listingId());
        String exits = spec.exits().stream().map(exit -> exit.strategyId() + '@' + exit.ruleVersion() + '#' + exit.parameterVersion())
                .reduce((a, b) -> a + " " + b).orElse("");
        List<String> versionColumns = Arrays.asList(spec.entry() == null ? "" : spec.entry().strategyId(),
                spec.entry() == null ? "" : String.valueOf(spec.entry().ruleVersion()), spec.entry() == null ? "" : spec.entry().parameterVersion(),
                exits, spec.sizeRule().name(), text(spec.slippagePercent()), spec.feeProfile(),
                spec.modelVersion().isEmpty() ? derivatives.modelVersion() : spec.modelVersion(), run.contractVersion(), String.valueOf(run.dataAsOf()));
        List<List<String>> rows = new ArrayList<>();
        for (SimulatedTrade trade : store.trades(id)) {
            List<VirtualFill> fills = new ArrayList<>(trade.entries());
            fills.addAll(trade.exits());
            if (fills.isEmpty()) fills.add(null);
            for (VirtualFill fill : fills) {
                List<String> row = new ArrayList<>(runColumns);
                row.addAll(Arrays.asList(trade.id(), trade.observation().map(Object::toString).orElse(""),
                        trade.planId().map(PlanId::value).orElse(""), trade.outcome().name()));
                if (fill == null) {
                    row.addAll(Arrays.asList("", "", "", "", "", "", "", "", ""));
                } else {
                    row.addAll(Arrays.asList(fill.side().name(), fill.intent() == null ? "" : fill.intent().label(), fill.certainty().name(),
                            text(fill.quantity()), text(fill.price()), fill.time() == null ? "" : fill.time().toString(),
                            fill.fee() == null ? "" : fill.fee().total().map(fee -> text(fee.amount())).orElse(""),
                            fill.fee() == null ? "" : fill.fee().status().label(), fill.fee() == null ? "" : fill.fee().tariffVersion()));
                }
                row.addAll(Arrays.asList(money(trade.result()), money(trade.conservative()), money(trade.favourable()),
                        trade.maxAdversePercent().map(ReplayEvaluation::text).orElse(""), trade.maxFavourablePercent().map(ReplayEvaluation::text).orElse(""),
                        trade.missedMovePercent().map(ReplayEvaluation::text).orElse("")));
                row.addAll(versionColumns);
                List<Finding> findings = new ArrayList<>(trade.findings());
                if (fill != null) findings.addAll(fill.findings());
                row.add(findings.stream().map(Finding::code).distinct().reduce((a, b) -> a + " " + b).orElse(""));
                row.add(fill == null || fill.fee() == null ? "" : fill.fee().total().map(Money::currency).orElse(""));
                row.add(trade.result().or(trade::conservative).or(trade::favourable).map(Money::currency).orElse(""));
                rows.add(row);
            }
        }
        return new CsvTable(headers, rows);
    }

    private static String text(BigDecimal value) {
        return value == null ? "" : value.toPlainString();
    }

    private static String money(Optional<Money> value) {
        return value.map(money -> money.amount().toPlainString()).orElse("");
    }

    // ── Virtual parallel portfolio ──────────────────────────────

    @Override public List<ShadowPosition> shadowPortfolio() {
        List<ShadowPosition> positions = new ArrayList<>();
        for (SimulationRun run : store.runs()) {
            if (run.spec().kind() != RunSpec.Kind.LIVE_SHADOW || run.state() == SimulationRun.State.FAILED) continue;
            Optional<Listing> signals = market.listing(run.spec().listingId(), List.of());
            Optional<Listing> listing = signals;
            if (signals.isPresent() && run.spec().entry() != null) {
                try {
                    // A run that trades a product is valued at the product's bid, not at the underlying's.
                    listing = product(run.spec(), plan(run.spec()), signals.get()).or(() -> signals);
                } catch (RuntimeException unclear) {
                    listing = Optional.empty();
                }
            }
            for (SimulatedTrade trade : store.trades(run.id())) {
                if (trade.outcome() == SimulatedTrade.Outcome.NO_ENTRY) continue;
                TradeDraft draft = TradeDraft.of(trade);
                if (!draft.entered()) continue;
                String prices = listing.map(ReplayMarket::currency).orElse("EUR");
                Books books = shadowBooks(run, draft, prices);
                String currency = books.currency();
                // A product that ended without a known payout is no holding any more: nothing to value, nothing realised,
                // but its cost stays bound.
                boolean endedUnvalued = Finding.contains(trade.findings(), ProductLife.ENDED_UNVALUED);
                BigDecimal open = draft.openQuantity();
                Optional<Money> value = Optional.empty();
                if (open.signum() > 0 && listing.isPresent() && !endedUnvalued) {
                    // Only a fresh bid values the open pieces; a stale or missing one leaves the value empty, as does a missing exchange rate.
                    QuoteSnapshot quote = quote(listing.get());
                    Optional<ExchangeRate> now = books.converts() ? market.rates().rate(prices, currency) : Optional.empty();
                    if (!books.converts() || now.isPresent()) {
                        value = quote.bid().fresh().map(bid -> now.map(rate -> rate.convert(bid)).orElse(bid)).map(bid -> new Money(bid.multiply(open), currency));
                    }
                }
                InstrumentRef product = listing.map(found -> new InstrumentRef(found.instrumentId(), "", "", ""))
                        .orElseGet(() -> new InstrumentRef(run.spec().listingId(), "", "", ""));
                BigDecimal openCost = draft.bought().signum() == 0 ? BigDecimal.ZERO
                        : books.stake(draft.entries).multiply(open).divide(draft.bought(), java.math.MathContext.DECIMAL64);
                Optional<Money> realised = draft.exits.isEmpty() || endedUnvalued ? Optional.empty() : trade.result()
                        .or(() -> books.net(draft.entries, draft.exits).map(net -> new Money(net.add(openCost), currency)));
                List<VirtualFill> fills = new ArrayList<>(trade.entries());
                fills.addAll(trade.exits());
                positions.add(new ShadowPosition(trade.planId().orElse(new PlanId(run.id().value())), product, endedUnvalued ? BigDecimal.ZERO : open,
                        new Money(openCost, currency), value, realised, fills));
            }
        }
        return positions;
    }

    /** The books of a shadow run: in the currency of its capital when the run converts and the days of this position have rates. */
    private Books shadowBooks(SimulationRun run, TradeDraft draft, String prices) {
        boolean converts = run.spec().initialCapital() != null && store.progress(run.id())
                .filter(progress -> Finding.contains(progress.findings(), CurrencyNotes.CONVERTED)).isPresent();
        if (!converts) return Books.plain(prices);
        List<VirtualFill> fills = new ArrayList<>(draft.entries);
        fills.addAll(draft.exits);
        LocalDate[] days = fills.stream().filter(TradeDraft::filled).map(fill -> Books.day(fill.time())).toArray(LocalDate[]::new);
        String account = run.spec().initialCapital().currency();
        return Books.possible(market.rates(), prices, account, days) ? new Books(market.rates(), prices, account, "") : Books.plain(prices);
    }

    private QuoteSnapshot quote(Listing listing) {
        try {
            return market.data().quote(listing);
        } catch (RuntimeException unavailable) {
            return QuoteSnapshot.unavailable(listing, "Kein Kurs.");
        }
    }
}
