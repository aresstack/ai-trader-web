package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.events.EventWatch;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.plan.ExitDecision;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.PositionStatus;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Watches the positions of plans that have a product: holdings, bid, the plan's exit rules and
 * the one sell draft they lead to. Everything here is reading, calculating and drafting; the
 * monitor holds no reference to a binding broker function.
 */
final class DefaultPositionMonitor implements PositionMonitor {
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Europe/Berlin");
    /** The depot of the bank is kept in euros, wherever a piece is traded. */
    private static final String DEPOT_CURRENCY = "EUR";

    private final TradingEnvironment environment;
    private final TradePlans plans;
    private final TradingData data;
    private final CostPlanning costs;
    private final PlanExits exits;
    private final Map<String, PositionStatus> statuses = new LinkedHashMap<>();
    private final Map<String, Map<String, ExitSignal>> raised = new HashMap<>();
    private final Map<String, ExitSignal> active = new HashMap<>();
    private final Map<String, PlannedOrder> drafts = new HashMap<>();
    private final List<Consumer<PositionStatus>> listeners = new CopyOnWriteArrayList<>();
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean dirty = new AtomicBoolean();
    private volatile boolean closed;
    private volatile PlanEvents events;

    DefaultPositionMonitor(TradingEnvironment environment, TradePlans plans, TradingData data, CostPlanning costs,
                           StrategyAnalysis strategies) {
        this.environment = environment;
        this.plans = plans;
        this.data = data;
        this.costs = costs;
        exits = new PlanExits(environment, data, strategies);
        subscriptions.add(plans.onChange(plan -> refreshLater()));
        subscriptions.add(data.followAccount(state -> refreshLater()));
    }

    /**
     * From now on every position also shows whether a report date falls into the plan's holding
     * time and one hint per changed date. Hints only: the sell decision never reads them.
     */
    void observeEvents(EventWatch watch) {
        if (closed || events != null) return;
        PlanEvents created = new PlanEvents(watch, this::refreshLater);
        events = created;
        subscriptions.add(created::close);
        refreshLater();
    }

    // ── Reading ─────────────────────────────────────────────────

    @Override public List<PositionStatus> positions() {
        refreshLater();
        synchronized (this) {
            return List.copyOf(statuses.values());
        }
    }

    @Override public Optional<PositionStatus> position(PlanId plan) {
        refreshLater();
        synchronized (this) {
            return Optional.ofNullable(statuses.get(plan.value()));
        }
    }

    @Override public Subscription onChange(Consumer<PositionStatus> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    @Override public void close() {
        closed = true;
        subscriptions.forEach(Subscription::close);
        subscriptions.clear();
        listeners.clear();
    }

    /** Recalculate on the worker; calls that arrive meanwhile fold into one more pass. */
    private void refreshLater() {
        if (closed) return;
        dirty.set(true);
        if (!running.compareAndSet(false, true)) return;
        try {
            environment.worker().execute(() -> {
                try {
                    while (dirty.getAndSet(false) && !closed) refresh();
                } finally {
                    running.set(false);
                }
                // A request that arrived between the last pass and the release gets its own pass.
                if (dirty.get()) refreshLater();
            });
        } catch (RuntimeException rejected) {
            running.set(false);
        }
    }

    private void refresh() {
        Instant now = environment.clock().instant();
        if (plans instanceof DefaultTradePlans own) own.expireOverdue(LocalDate.ofInstant(now, DEFAULT_ZONE));
        List<PositionStatus> changed = new ArrayList<>();
        Map<String, PositionStatus> next = new LinkedHashMap<>();
        for (TradePlan plan : plans.plans()) {
            PlanVersion current = plan.current();
            if (current.product().isEmpty() || current.state() == ThesisState.CLOSED) continue;
            PositionStatus status;
            try {
                status = status(plan, now);
            } catch (RuntimeException failure) {
                status = new PositionStatus(plan, current.product().get(), Holdings.unavailable(null, current.product().get().instrumentId(),
                        "Auswertung fehlgeschlagen."), Sourced.unavailable("", "Auswertung fehlgeschlagen."), null, null, null, null, null, null,
                        List.of(Finding.warning(Finding.Codes.NOT_AVAILABLE, "Die Position konnte nicht ausgewertet werden: " + failure.getMessage())));
            }
            next.put(plan.id().value(), status);
        }
        synchronized (this) {
            next.forEach((id, status) -> {
                if (!status.equals(statuses.get(id))) changed.add(status);
            });
            statuses.clear();
            statuses.putAll(next);
            raised.keySet().retainAll(next.keySet());
            active.keySet().retainAll(next.keySet());
            drafts.keySet().retainAll(next.keySet());
        }
        exits.retain(next.keySet());
        changed.forEach(status -> listeners.forEach(listener -> listener.accept(status)));
    }

    // ── One position ────────────────────────────────────────────

    private PositionStatus status(TradePlan plan, Instant now) {
        String key = plan.id().value();
        PlanVersion current = plan.current();
        InstrumentRef product = current.product().get();
        List<Finding> findings = new ArrayList<>();
        AccountState account = data.account();
        Holdings holdings = account == null || account.account() == null
                ? Holdings.unavailable(null, product.instrumentId(), "Kein Depot ausgewählt oder keine Kontodaten.")
                : costs.holdings(account, product.instrumentId());
        Listing listing = data.listings(product).stream().findFirst().orElse(null);
        Sourced<BigDecimal> bid = listing == null ? Sourced.unavailable("", "Kein Handelsplatz bekannt.") : data.quote(listing).bid();
        AccountPosition position = account == null || !account.positionsKnown() ? null : account.positions().stream()
                .filter(candidate -> product.instrumentId().equals(candidate.instrumentId())).findFirst().orElse(null);
        BigDecimal total = holdings.status() == Holdings.Status.RECONCILED ? holdings.total()
                : position == null ? null : position.quantity();

        if (holdings.confirmedFlat()) {
            // The position is closed: its signals and the draft for its pieces are done with.
            synchronized (this) {
                raised.remove(key);
                active.remove(key);
                drafts.remove(key);
            }
            if (events != null) events.forget(key);
            return new PositionStatus(plan, product, holdings, bid, Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                    Optional.empty(), List.of(), findings);
        }
        if (holdings.status() != Holdings.Status.RECONCILED) {
            findings.add(Finding.warning(Finding.Codes.HOLDINGS_UNRELIABLE, "Der Bestand ist nicht abgeglichen ("
                    + (holdings.note().isBlank() ? holdings.status().name() : holdings.note()) + "); freie Stücke werden nicht ausgewiesen."));
        }

        PlanEvents calendarHints = events;
        if (calendarHints != null && listing != null) {
            try {
                calendarHints.findings(plan, PlanExits.since(plan), data.calendar(listing.exchangeId()), DEFAULT_ZONE).forEach(finding -> add(findings, finding));
            } catch (RuntimeException failure) {
                add(findings, Finding.info(Finding.Codes.NOT_AVAILABLE, "Der Ereigniskalender konnte nicht geprüft werden: " + failure.getMessage()));
            }
        }

        Optional<Instant> nextCheck = Optional.empty();
        if (listing != null && position != null && total != null && total.signum() > 0 && position.averageCost() != null
                && position.averageCost().signum() > 0) {
            nextCheck = evaluateExits(plan, listing, position, total, findings);
        } else if (total != null && total.signum() > 0) {
            findings.add(Finding.info(Finding.Codes.DATA_MISSING, "Einstandskurs oder Handelsplatz fehlen; die Ausstiegsregeln werden nicht ausgewertet."));
        }
        LocalDate deadline = current.thesis().deadline();
        if (nextCheck.isEmpty() && deadline != null && current.state() == ThesisState.ACTIVE) {
            nextCheck = Optional.of(deadline.plusDays(1).atStartOfDay(DEFAULT_ZONE).toInstant()).filter(now::isBefore);
        }

        List<ExitSignal> signals;
        ExitSignal held;
        synchronized (this) {
            signals = List.copyOf(raised.getOrDefault(key, Map.of()).values());
            held = active.get(key);
        }
        List<PlannedOrder> open = new ArrayList<>();
        if (!signals.isEmpty()) {
            ExitDecision decision = settle(plan, signals, held, holdings, listing, bid, position, now);
            decision.draft().ifPresent(open::add);
            decision.findings().forEach(finding -> add(findings, finding));
        }

        Optional<Money> unrealised = Optional.empty();
        Optional<BreakEven> breakEven = Optional.empty();
        if (total != null && total.signum() > 0 && position != null && position.averageCost() != null && listing != null) {
            Money stake = new Money(position.averageCost().multiply(total), DEPOT_CURRENCY);
            String issuer = tariffIssuer(current, product);
            String group = tariffGroup(current, product);
            Optional<Money> volume = bid.fresh().flatMap(price -> inDepot(price.multiply(total), listing));
            if (volume.isPresent()) {
                FeeQuote fee = costs.fee(new FeeRequest("", "", DirectTrading.names(listing, issuer), issuer, group, OrderDraft.Side.SELL,
                        OrderDraft.Type.MARKET, total, volume.get(), now, 1));
                Optional<Money> cost = fee.total().filter(amount -> amount.currency().equals(DEPOT_CURRENCY));
                if (cost.isPresent()) unrealised = Optional.of(volume.get().minus(cost.get()).minus(stake));
                else add(findings, Finding.info(Finding.Codes.FEE_UNKNOWN, "Verkaufskosten unbekannt; das offene Ergebnis wird nicht als Nettowert ausgewiesen."));
            } else if (bid.fresh().isPresent()) {
                add(findings, Finding.info(Finding.Codes.DATA_MISSING, "Der Wechselkurs für " + listing.currency() + " fehlt; das offene Ergebnis bleibt offen."));
            }
            // The remainder is planned only after a partial sale has actually been executed.
            boolean partlySold = account != null && account.orders().stream().anyMatch(order -> soldSome(order, product));
            Optional<Money> stakeThere = partlySold ? atVenue(stake, listing) : Optional.empty();
            if (stakeThere.isPresent()) breakEven = breakEven(listing, issuer, group, total, stakeThere.get(), bid, now, findings);
        }
        add(findings, Finding.info(Finding.Codes.DATA_MISSING, "Das realisierte Ergebnis kommt aus der Handelshistorie und wird hier nicht geschätzt."));
        return new PositionStatus(plan, product, holdings, bid, nextCheck, open, breakEven, Optional.empty(), unrealised, signals, findings);
    }

    /**
     * Issuer for the fee tariff: from the plan's product terms, otherwise from the instrument's
     * master data, the same way the cost preview decides. Empty when neither tells.
     */
    private String tariffIssuer(PlanVersion version, InstrumentRef product) {
        Optional<String> fromTerms = version.productTerms().map(DerivativeTerms::issuer).filter(text -> text != null && !text.isEmpty());
        if (fromTerms.isPresent() || product == null) return fromTerms.orElse("");
        try {
            return data.instrument(product).map(com.aresstack.aitrader.domain.Instrument::issuer).orElse("");
        } catch (RuntimeException unavailable) {
            return "";
        }
    }

    /** Product group for the fee tariff, with the same fallback as {@link #tariffIssuer}. */
    private String tariffGroup(PlanVersion version, InstrumentRef product) {
        String fromTerms = version.productTerms().map(terms -> terms.type().tariffGroup()).orElse("");
        if (!fromTerms.isEmpty() || product == null) return fromTerms;
        try {
            return data.instrument(product).map(instrument -> ProductType.tariffGroupOf(instrument.type())).orElse("");
        } catch (RuntimeException unavailable) {
            return "";
        }
    }

    private static boolean soldSome(BrokerOrderState order, InstrumentRef product) {
        return order.side() == OrderDraft.Side.SELL && product.instrumentId().equals(order.instrumentId())
                && order.executed() != null && order.executed().signum() > 0;
    }

    /** An amount at the prices of a venue, in the currency of the depot; empty without a rate. */
    private Optional<Money> inDepot(BigDecimal amount, Listing listing) {
        return rate(listing.currency(), DEPOT_CURRENCY).map(rate -> new Money(amount.multiply(rate), DEPOT_CURRENCY));
    }

    /** The other way round: what the pieces cost, in the currency they are sold in. */
    private Optional<Money> atVenue(Money amount, Listing listing) {
        String currency = listing.currency().isBlank() ? DEPOT_CURRENCY : listing.currency();
        return rate(DEPOT_CURRENCY, currency).map(rate -> new Money(amount.amount().multiply(rate), currency));
    }

    private Optional<BigDecimal> rate(String from, String to) {
        return from.isBlank() || from.equalsIgnoreCase(to) ? Optional.of(BigDecimal.ONE) : data.fxRate(from, to).known().filter(rate -> rate.signum() > 0);
    }

    /** @param stake what the pieces cost, in the currency of the venue */
    private Optional<BreakEven> breakEven(Listing listing, String issuer, String group, BigDecimal total,
                                          Money stake, Sourced<BigDecimal> bid, Instant now, List<Finding> findings) {
        try {
            List<FifoLots.Lot> lots = List.of(new FifoLots.Lot("Bestand", null, total, stake.amount()));
            SalePlanRequest request = new SalePlanRequest(listing, issuer, group, lots, List.of(), List.of(), null, bid, null, null,
                    null, null, DirectTrading.names(listing, issuer), data.priceGrid(listing), now);
            return Optional.of(costs.breakEven(request, total, stake));
        } catch (RuntimeException unavailable) {
            add(findings, Finding.info(Finding.Codes.NOT_AVAILABLE, "Gewinnschwelle des Restbestands nicht berechenbar: " + unavailable.getMessage()));
            return Optional.empty();
        }
    }

    /** Ask the plan's exit rules and remember what they raised; returns the next scheduled check. */
    private Optional<Instant> evaluateExits(TradePlan plan, Listing listing, AccountPosition position, BigDecimal total, List<Finding> findings) {
        String key = plan.id().value();
        add(findings, Finding.info(Finding.Codes.DATA_MISSING, "Die Einstiegszeit ist aus der Produktwahl im Plan abgeleitet; die tatsächliche Ausführungszeit liefert die Handelshistorie."));
        PlanExits.Said said = exits.evaluate(key, plan, new PlanExits.Held(listing, PlanExits.since(plan), position.averageCost(), DEPOT_CURRENCY, total));
        said.findings().forEach(finding -> add(findings, finding));
        synchronized (this) {
            Map<String, ExitSignal> all = raised.computeIfAbsent(key, ignored -> new LinkedHashMap<>());
            said.signals().forEach(signal -> all.put(keyOf(signal), signal));
        }
        return said.nextCheck();
    }

    // ── Decisions ───────────────────────────────────────────────

    @Override public ExitDecision decide(PlanId planId, List<ExitSignal> signals) {
        TradePlan plan = plans.plan(planId).orElseThrow(() -> new IllegalArgumentException("Unbekannter Handelsplan: " + planId + "."));
        InstrumentRef product = plan.current().product()
                .orElseThrow(() -> new IllegalStateException("Der Plan hat noch kein Produkt; es gibt keinen Bestand zu verkaufen."));
        Instant now = environment.clock().instant();
        AccountState account = data.account();
        Holdings holdings = account == null || account.account() == null
                ? Holdings.unavailable(null, product.instrumentId(), "Kein Depot ausgewählt oder keine Kontodaten.")
                : costs.holdings(account, product.instrumentId());
        Listing listing = data.listings(product).stream().findFirst().orElse(null);
        Sourced<BigDecimal> bid = listing == null ? Sourced.unavailable("", "Kein Handelsplatz bekannt.") : data.quote(listing).bid();
        AccountPosition position = account == null || !account.positionsKnown() ? null : account.positions().stream()
                .filter(candidate -> product.instrumentId().equals(candidate.instrumentId())).findFirst().orElse(null);
        ExitSignal held;
        synchronized (this) {
            Map<String, ExitSignal> all = raised.computeIfAbsent(planId.value(), ignored -> new LinkedHashMap<>());
            for (ExitSignal signal : signals) all.put(keyOf(signal), signal);
            held = active.get(planId.value());
        }
        ExitDecision decision = settle(plan, signals, held, holdings, listing, bid, position, now);
        refreshLater();
        return decision;
    }

    @Override public ExitDecision raise(ExitSignal signal) {
        return decide(signal.planId(), List.of(signal));
    }

    private static String keyOf(ExitSignal signal) {
        return signal.observation() != null ? signal.observation().value()
                : "manual:" + signal.intent() + ':' + signal.confirmedAt().getEpochSecond();
    }

    /** Decide, remember the one draft for these pieces and add what the cost planning says about a partial sale. */
    private ExitDecision settle(TradePlan plan, List<ExitSignal> signals, ExitSignal held, Holdings holdings, Listing listing,
                                Sourced<BigDecimal> bid, AccountPosition position, Instant now) {
        String key = plan.id().value();
        ExitDecision decision = ExitArbiter.decide(plan.id(), signals, held, holdings, listing, bid, environment.mode(), now);
        synchronized (this) {
            if (decision.draft().isPresent()) {
                PlannedOrder existing = drafts.get(key);
                // The same decision keeps its draft, so a tick or a reconnect never creates a second one.
                if (existing != null && existing.id().equals(decision.draft().get().id())
                        && existing.quantity().compareTo(decision.draft().get().quantity()) == 0) {
                    decision = new ExitDecision(decision.holdings(), decision.winner(), Optional.of(existing), decision.superseded(),
                            decision.ambiguous(), decision.findings());
                } else {
                    drafts.put(key, decision.draft().get());
                }
                active.put(key, decision.winner().get());
            } else if (holdings != null && holdings.status() == Holdings.Status.RECONCILED) {
                drafts.remove(key);
                active.remove(key);
            }
        }
        if (decision.draft().isPresent() && decision.draft().get().intent() == OrderIntent.PARTIAL_PROFIT && position != null
                && position.averageCost() != null && listing != null) {
            decision = withSplitCheck(plan, decision, holdings, listing, bid, position, now);
        }
        return decision;
    }

    /** E1: let the cost planning check quantity, volume and fees of the partial sale and of the remainder. */
    private ExitDecision withSplitCheck(TradePlan plan, ExitDecision decision, Holdings holdings, Listing listing, Sourced<BigDecimal> bid,
                                        AccountPosition position, Instant now) {
        List<Finding> findings = new ArrayList<>(decision.findings());
        PlannedOrder draft = decision.draft().get();
        try {
            BigDecimal total = holdings.total();
            PlanVersion current = plan.current();
            Money stake = atVenue(new Money(position.averageCost().multiply(total), DEPOT_CURRENCY), listing)
                    .orElseThrow(() -> new IllegalStateException("Der Wechselkurs für " + listing.currency() + " fehlt."));
            List<FifoLots.Lot> lots = List.of(new FifoLots.Lot("Bestand", null, total, stake.amount()));
            InstrumentRef traded = current.product().orElse(null);
            String issuer = tariffIssuer(current, traded);
            SalePlanRequest request = new SalePlanRequest(listing, issuer,
                    tariffGroup(current, traded), lots, List.of(),
                    List.of(new SalePlanRequest.Leg(draft.quantity(), draft.draft().limit(), OrderIntent.PARTIAL_PROFIT)), null, bid,
                    null, null, null, null, DirectTrading.names(listing, issuer), data.priceGrid(listing), now);
            SalePlan plan1 = costs.planExit(request);
            plan1.findings().forEach(finding -> add(findings, finding));
            if (!plan1.splitFeasible()) {
                add(findings, Finding.warning(Finding.Codes.SPLIT_IMPOSSIBLE, "Für eine Staffelung in zwei Verkäufe fehlen "
                        + plan1.missingQuantity().toPlainString() + " Stück. Alternativen: Gesamtverkauf oder Position behalten; kein automatischer Zukauf."));
            }
        } catch (RuntimeException unavailable) {
            add(findings, Finding.info(Finding.Codes.NOT_AVAILABLE, "Die Kostenprüfung des Teilverkaufs ist nicht verfügbar: " + unavailable.getMessage()));
        }
        return new ExitDecision(decision.holdings(), decision.winner(), decision.draft(), decision.superseded(), decision.ambiguous(), findings);
    }

    private static void add(List<Finding> findings, Finding finding) {
        if (!findings.contains(finding)) findings.add(finding);
    }
}
