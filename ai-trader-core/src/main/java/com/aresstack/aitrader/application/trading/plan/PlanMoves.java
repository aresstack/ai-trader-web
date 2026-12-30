package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Objects;
import java.util.function.BiFunction;

/**
 * Moves one price of a kept plan, as when its line is dragged in a chart. The plan gets a new version whose reason says
 * by itself what has changed. Pieces that follow from the risk are worked out again; those the user named stay.
 */
public final class PlanMoves {
    private final TradePlans plans;
    private final BiFunction<TradePlan, PlanLevels, PlanSize> sizes;
    private final Clock clock;

    /** @param sizes the pieces a plan allows at other prices; may block, and fail when they cannot be told */
    public PlanMoves(TradePlans plans, BiFunction<TradePlan, PlanLevels, PlanSize> sizes, Clock clock) {
        this.plans = Objects.requireNonNull(plans, "plans");
        this.sizes = Objects.requireNonNull(sizes, "sizes");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Blocks.
     *
     * @throws IllegalArgumentException with a German sentence when the price makes no sense there
     */
    public TradePlan move(PlanId id, PlanPrice which, BigDecimal price) {
        TradePlan plan = plans.plan(id).orElseThrow(() -> new IllegalArgumentException("Diesen Plan gibt es nicht mehr."));
        PlanVersion now = plan.current();
        PlanLevels before = now.levels().orElseThrow(() -> new IllegalArgumentException("Dieser Plan hat keine Kurse."));
        PlanDraft draft = PlanDraft.of(now).withLevels(sized(plan, which.at(before, price)));
        // The version may have been written over while the pieces were worked out: then the newest one gets the price.
        TradePlan newest = plans.plan(id).orElse(plan);
        if (newest.current().number() != now.number()) return move(id, which, price);
        return draft.change(now, draft.thesis(now.thesis(), clock.instant(), now.thesis().deadline()))
                .map(change -> plans.revise(id, change, draft.reason(now))).orElse(plan);
    }

    /** The number stays open when it cannot be told; the plan window works it out as soon as it can. */
    private PlanLevels sized(TradePlan plan, PlanLevels levels) {
        if (levels.maxLoss() == null) return levels;
        PlanLevels open = levels.withQuantity(null);
        try {
            return open.withQuantity(sizes.apply(plan, open).quantity());
        } catch (RuntimeException unknown) {
            return open;
        }
    }
}
