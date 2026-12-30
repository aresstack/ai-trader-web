package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Versioned trade plans on top of a store. Every change appends a version; nothing that was
 * written is edited, so an earlier forecast stays readable exactly as it was made.
 */
final class DefaultTradePlans implements TradePlans {
    private final TradingEnvironment environment;
    private final TradePlanStore store;
    private final TradingData data;
    private final Map<String, TradePlan> plans = new LinkedHashMap<>();
    private final List<Consumer<TradePlan>> listeners = new CopyOnWriteArrayList<>();

    DefaultTradePlans(TradingEnvironment environment, TradePlanStore store, TradingData data) {
        this.environment = environment;
        this.store = store;
        this.data = data;
        for (TradePlan plan : store.load()) plans.put(plan.id().value(), plan);
    }

    @Override public TradePlan open(InstrumentRef underlyingInstrument, Thesis thesis, TradePlan.OpenedFrom from) {
        return open(underlyingInstrument, thesis, from, null);
    }

    @Override public TradePlan open(InstrumentRef underlyingInstrument, Thesis thesis, TradePlan.OpenedFrom from, PlanChange change) {
        Objects.requireNonNull(underlyingInstrument, "underlyingInstrument");
        Objects.requireNonNull(thesis, "thesis");
        Instant now = environment.clock().instant();
        PlanVersion first = new PlanVersion(1, now, "Plan eröffnet", thesis, ThesisState.ACTIVE, "", Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), List.of(), null, TradingContracts.VERSION);
        if (change != null) first = next(first, change, 1, first.reason());
        TradePlan plan = new TradePlan(new PlanId("plan-" + UUID.randomUUID()), resolve(underlyingInstrument),
                underlyingInstrument, environment.mode(), from, List.of(first));
        return keep(plan);
    }

    /** The unique underlying behind the instrument; a plan on an ambiguous or unknown one stays without. */
    private Optional<UnderlyingId> resolve(InstrumentRef instrument) {
        try {
            UnderlyingLink link = data.underlying(instrument);
            return link == null ? Optional.empty() : link.underlying();
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    @Override public TradePlan revise(PlanId id, PlanChange change, String reason) {
        Objects.requireNonNull(change, "change");
        TradePlan plan;
        synchronized (this) {
            plan = plans.get(id.value());
        }
        if (plan == null) throw new IllegalArgumentException("Unbekannter Handelsplan: " + id + ".");
        PlanVersion current = plan.current();
        boolean needsReason = change.thesis() != null && !change.thesis().equals(current.thesis())
                || change.product() != null && current.product().map(product -> !product.sameInstrument(change.product())).orElse(false)
                || change.state() != null && change.state() != current.state();
        if (needsReason && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("Eine geänderte These, Frist oder Produktwahl braucht eine Begründung.");
        }
        return keep(plan.with(next(current, change, current.number() + 1, reason)));
    }

    /** What the change says, and everything else as it was. */
    private PlanVersion next(PlanVersion current, PlanChange change, int number, String reason) {
        Thesis thesis = change.thesis() != null ? change.thesis() : current.thesis();
        ThesisState state = change.state() != null ? change.state() : current.state();
        // A new thesis or a moved deadline on an expired plan is the documented extension; it is active again.
        if (change.state() == null && change.thesis() != null && current.state() == ThesisState.EXPIRED) state = ThesisState.ACTIVE;
        return new PlanVersion(number, environment.clock().instant(), reason, thesis, state,
                change.chartDeviation() != null ? change.chartDeviation() : current.chartDeviation(),
                change.product() != null ? Optional.of(change.product()) : current.product(),
                change.productTerms() != null ? Optional.of(change.productTerms()) : change.product() != null ? Optional.empty() : current.productTerms(),
                change.profile() != null ? Optional.of(change.profile()) : current.profile(),
                change.entry() != null ? Optional.of(change.entry()) : current.entry(),
                change.exits() != null ? change.exits() : current.exits(),
                change.limits() != null ? change.limits() : current.limits(), TradingContracts.VERSION,
                change.levels() != null ? Optional.of(change.levels()) : levels(current, change));
    }

    /** The prices of the share stay when another product is taken; the number of pieces belonged to the old one. */
    private static Optional<PlanLevels> levels(PlanVersion current, PlanChange change) {
        boolean other = change.product() != null && !current.product().map(change.product()::sameInstrument).orElse(false);
        return other ? current.levels().map(levels -> levels.withQuantity(null)) : current.levels();
    }

    private TradePlan keep(TradePlan plan) {
        synchronized (this) {
            store.save(plan);
            plans.put(plan.id().value(), plan);
        }
        listeners.forEach(listener -> listener.accept(plan));
        return plan;
    }

    @Override public synchronized Optional<TradePlan> plan(PlanId id) {
        return id == null ? Optional.empty() : Optional.ofNullable(plans.get(id.value()));
    }

    @Override public synchronized List<TradePlan> plans() {
        List<TradePlan> all = new ArrayList<>(plans.values());
        all.sort(Comparator.comparing((TradePlan plan) -> plan.current().createdAt()).reversed());
        return all;
    }

    @Override public Subscription onChange(Consumer<TradePlan> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /**
     * Mark active plans whose deadline has passed as expired, each with a version of its own, so
     * the earlier versions keep showing the forecast as it stood. Returns the plans that changed.
     */
    List<TradePlan> expireOverdue(LocalDate today) {
        List<TradePlan> overdue;
        synchronized (this) {
            overdue = plans.values().stream().filter(plan -> plan.current().state() == ThesisState.ACTIVE
                    && plan.current().thesis().deadline() != null && today.isAfter(plan.current().thesis().deadline())).toList();
        }
        List<TradePlan> changed = new ArrayList<>();
        for (TradePlan plan : overdue) {
            changed.add(revise(plan.id(), PlanChange.state(ThesisState.EXPIRED),
                    "Frist " + plan.current().thesis().deadline() + " ohne Verlängerung abgelaufen (automatisch vermerkt)."));
        }
        return changed;
    }
}
