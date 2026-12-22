package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.OrderCapabilities;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The valid prices of one product at one venue: a tick size per price range. Immutable. With no
 * steps the grid is unknown: every check answers "not verified" and nothing is rounded, so a
 * limit the user entered never changes silently.
 *
 * @param steps tick size from a lower bound (inclusive) up to the next step's bound
 */
public record PriceGrid(List<Step> steps) {
    public record Step(BigDecimal from, BigDecimal tick) {
        public Step {
            if (from == null || from.signum() < 0) throw new IllegalArgumentException("Range start must not be negative.");
            if (tick == null || tick.signum() <= 0) throw new IllegalArgumentException("Tick must be positive.");
        }
    }

    public PriceGrid {
        steps = steps == null ? List.of() : steps.stream().sorted(Comparator.comparing(Step::from)).toList();
    }

    public static PriceGrid unknown() {
        return new PriceGrid(List.of());
    }

    /** One tick size for every price, starting at zero. */
    public static PriceGrid uniform(String tick) {
        return new PriceGrid(List.of(new Step(BigDecimal.ZERO, new BigDecimal(tick))));
    }

    public static PriceGrid of(OrderCapabilities capabilities) {
        return new PriceGrid(capabilities.priceSteps().stream().map(step -> new Step(step.from(), step.tick())).toList());
    }

    public boolean known() {
        return !steps.isEmpty();
    }

    /** Tick size in force at a price; empty when the grid is unknown or starts above the price. */
    public Optional<BigDecimal> tickAt(BigDecimal price) {
        return stepAt(price).map(Step::tick);
    }

    /** Whether the price lies on the grid; empty when that cannot be verified. */
    public Optional<Boolean> valid(BigDecimal price) {
        if (price == null || price.signum() <= 0) return Optional.of(false);
        return stepAt(price).map(step -> price.subtract(step.from()).remainder(step.tick()).signum() == 0);
    }

    /**
     * Smallest valid price that is at least {@code price}; empty when the grid is unknown. When
     * rounding up crosses into the next range, that range's tick applies from its lower bound.
     */
    public Optional<BigDecimal> atLeast(BigDecimal price) {
        if (!known() || price == null) return Optional.empty();
        if (price.compareTo(steps.get(0).from()) < 0) return Optional.of(positive(steps.get(0)));
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            BigDecimal upper = i + 1 < steps.size() ? steps.get(i + 1).from() : null;
            if (upper != null && price.compareTo(upper) >= 0) continue;
            BigDecimal ticks = price.subtract(step.from()).divide(step.tick(), 0, RoundingMode.CEILING);
            BigDecimal candidate = step.from().add(ticks.multiply(step.tick()));
            if (upper != null && candidate.compareTo(upper) > 0) candidate = upper;
            return Optional.of(candidate.signum() == 0 ? positive(step) : candidate);
        }
        return Optional.empty();
    }

    /** Largest valid price that is at most {@code price}; empty when the grid is unknown or the price lies below it. */
    public Optional<BigDecimal> atMost(BigDecimal price) {
        return stepAt(price).map(step -> {
            BigDecimal ticks = price.subtract(step.from()).divide(step.tick(), 0, RoundingMode.FLOOR);
            return step.from().add(ticks.multiply(step.tick()));
        }).filter(value -> value.signum() > 0);
    }

    /** Smallest valid price strictly above {@code price}; empty when the grid is unknown. */
    public Optional<BigDecimal> above(BigDecimal price) {
        if (!known() || price == null) return Optional.empty();
        if (price.compareTo(steps.get(0).from()) < 0) return Optional.of(positive(steps.get(0)));
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            BigDecimal upper = i + 1 < steps.size() ? steps.get(i + 1).from() : null;
            if (upper != null && price.compareTo(upper) >= 0) continue;
            BigDecimal ticks = price.subtract(step.from()).divide(step.tick(), 0, RoundingMode.FLOOR).add(BigDecimal.ONE);
            BigDecimal candidate = step.from().add(ticks.multiply(step.tick()));
            return Optional.of(upper != null && candidate.compareTo(upper) > 0 ? upper : candidate);
        }
        return Optional.empty();
    }

    private static BigDecimal positive(Step step) {
        return step.from().signum() > 0 ? step.from() : step.tick();
    }

    private Optional<Step> stepAt(BigDecimal price) {
        if (price == null) return Optional.empty();
        Step match = null;
        for (Step step : steps) {
            if (price.compareTo(step.from()) >= 0) match = step;
        }
        return Optional.ofNullable(match);
    }
}
