package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Alarms at the entry, the stop and the target of a plan. Once set they go along with it: a stop that is moved takes its
 * alarm with it, whoever moves it and wherever, and the alarms of a plan that is over are gone. They watch the share,
 * whose prices those of a plan are, also when a warrant is bought.
 *
 * <p>Thread-safe; no call blocks.
 */
public final class PlanAlarms implements AutoCloseable {
    /** Shown where an alarm says who has set it. */
    static final String BY = "Handelsplan";
    private static final String KEY = "plan:";
    /** An alarm at an entry nearer than this part of the price would go off at once. */
    private static final double THERE = 0.002;
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private final TradePlans plans;
    private final Supplier<Optional<AlertDesk>> alerts;
    private final Subscription following;

    /** @param alerts asked every time, for the desk may come later than this */
    public PlanAlarms(TradePlans plans, Supplier<Optional<AlertDesk>> alerts) {
        this.plans = Objects.requireNonNull(plans, "plans");
        this.alerts = Objects.requireNonNull(alerts, "alerts");
        following = plans.onChange(this::follow);
    }

    /** Whether there is somebody who watches. */
    public boolean possible() {
        return alerts.get().isPresent();
    }

    /** The prices of a plan that are being watched. */
    public Set<PlanPrice> on(PlanId plan) {
        Set<PlanPrice> on = EnumSet.noneOf(PlanPrice.class);
        AlertDesk desk = alerts.get().orElse(null);
        if (desk == null || plan == null) return on;
        for (PlanPrice which : PlanPrice.values()) {
            if (desk.view(key(plan, which)).filter(PlanAlarms::watched).isPresent()) on.add(which);
        }
        return on;
    }

    /** Whether an alarm tells of this price, or has told already. */
    public boolean tells(PlanId plan, PlanPrice which) {
        return alerts.get().flatMap(desk -> desk.view(key(plan, which))).filter(view -> watched(view) || view.alert().last() != null).isPresent();
    }

    private static boolean watched(AlertView view) {
        return view.state() == AlertView.State.ARMED || view.state() == AlertView.State.WAITING;
    }

    /**
     * Watches the prices of a plan. The entry is left out when the price stands there already.
     *
     * @param venue whose prices count; in the currency of the plan
     * @param now   price of the share there; {@code null} when it is not known
     * @return what is watched now
     */
    public Set<PlanPrice> set(TradePlan plan, Instrument share, Listing venue, BigDecimal now) {
        AlertDesk desk = alerts.get().orElseThrow(() -> new IllegalStateException("Alarme gibt es gerade nicht."));
        PlanLevels levels = plan.current().levels().orElseThrow(() -> new IllegalStateException("Dieser Plan hat keine Kurse."));
        List<AlertRequest> requests = new ArrayList<>();
        for (PlanPrice which : PlanPrice.values()) {
            if (which == PlanPrice.ENTRY && there(levels.entry(), now)) desk.remove(key(plan.id(), which));
            else requests.add(request(plan, levels, which, share, venue, now));
        }
        desk.addAll(requests);
        return on(plan.id());
    }

    /** Whether the price stands at the entry already, or so near that nobody would wait for it. */
    public static boolean there(BigDecimal entry, BigDecimal now) {
        return now != null && now.signum() > 0 && Math.abs(entry.doubleValue() / now.doubleValue() - 1) < THERE;
    }

    /** Watches none of them any more. */
    public void remove(PlanId plan) {
        alerts.get().ifPresent(desk -> {
            for (PlanPrice which : PlanPrice.values()) desk.remove(key(plan, which));
        });
    }

    /** Called on any thread when an alarm was set, went off or is gone. */
    public Subscription onChange(Runnable listener) {
        return alerts.get().map(desk -> desk.onChange(listener)).orElse(() -> { });
    }

    /** The plan an alarm belongs to; empty for any other alarm. */
    public Optional<TradePlan> plan(Alert alert) {
        int end = alert.key().lastIndexOf(':');
        return !alert.key().startsWith(KEY) || end <= KEY.length() ? Optional.empty() : plans.plan(new PlanId(alert.key().substring(KEY.length(), end)));
    }

    /** Whether the line of the plan in the charts stands for this alarm, so that it needs none of its own. */
    public boolean drawn(Alert alert) {
        if (!alert.on() || !(alert.condition() instanceof PriceCondition condition)) return false;
        return plan(alert).filter(plan -> running(plan.current().state())).flatMap(plan -> plan.current().levels())
                .filter(levels -> Arrays.stream(PlanPrice.values()).anyMatch(which -> alert.key().endsWith(":" + name(which)) && which.of(levels).compareTo(condition.price()) == 0))
                .isPresent();
    }

    // ---- going along with the plan ----

    private void follow(TradePlan changed) {
        AlertDesk desk = alerts.get().orElse(null);
        if (desk == null) return;
        PlanVersion version = changed.current();
        for (PlanPrice which : PlanPrice.values()) {
            AlertView view = desk.view(key(changed.id(), which)).orElse(null);
            if (view == null) continue;
            Alert alert = view.alert();
            boolean over = !running(version.state()) || which == PlanPrice.ENTRY && version.state() != ThesisState.ACTIVE || version.levels().isEmpty();
            if (over) {
                desk.remove(alert.id());
                continue;
            }
            // What has gone off stays as it is: the user has yet to see it, or has seen it already.
            if (!watched(view)) continue;
            PlanLevels levels = version.levels().get();
            AlertRequest wanted = request(changed, levels, which, alert.instrument(), alert.listing(), Optional.ofNullable(view.spot()).map(Spot::price).orElse(null));
            boolean same = alert.condition() instanceof PriceCondition condition && condition.price().compareTo(which.of(levels)) == 0
                    && Objects.equals(alert.until(), wanted.until());
            if (!same) desk.change(alert.id(), wanted);
        }
    }

    /** A plan whose time is up may still be in the depot, so its stop and its target go on counting. */
    private static boolean running(ThesisState state) {
        return state == ThesisState.ACTIVE || state == ThesisState.EXPIRED;
    }

    private static AlertRequest request(TradePlan plan, PlanLevels levels, PlanPrice which, Instrument share, Listing venue, BigDecimal now) {
        PriceCondition condition = switch (which) {
            case ENTRY -> PriceCondition.towards(levels.entry(), now);
            case STOP -> PriceCondition.below(levels.stop());
            case TARGET -> PriceCondition.above(levels.target());
        };
        String note = switch (which) {
            case ENTRY -> "Der Einstieg aus deinem Handelsplan ist erreicht.";
            case STOP -> "Der Stopp aus deinem Handelsplan ist erreicht, die Idee ist damit hinfällig.";
            case TARGET -> "Das Ziel aus deinem Handelsplan ist erreicht.";
        };
        // After its last day nobody wants to begin with the plan; what was bought still has its stop.
        Instant until = which != PlanPrice.ENTRY || plan.current().thesis().deadline() == null ? null
                : plan.current().thesis().deadline().plusDays(1).atStartOfDay(ZONE).toInstant();
        return AlertRequest.of(share, venue, condition).note(note).by(BY).key(key(plan.id(), which)).until(until);
    }

    private static String key(PlanId plan, PlanPrice which) {
        return KEY + plan.value() + ":" + name(which);
    }

    private static String name(PlanPrice which) {
        return which.name().toLowerCase(Locale.ROOT);
    }

    @Override public void close() {
        following.close();
    }
}
