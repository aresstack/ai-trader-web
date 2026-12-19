package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Order forms a venue accepts for one listing and account.
 *
 * <p>The source says how far the values can be trusted. {@link Source#UNKNOWN} means no confirmed
 * read contract delivered them: the sets are then empty and must not be read as "not supported".
 * {@link Source#SYNTHETIC} values come from the demo adapter and only serve UI development.
 */
public record OrderCapabilities(Source source, String note, Set<OrderDraft.Type> types,
                                Set<OrderDraft.Validity> validities, Set<OrderDraft.Restriction> restrictions,
                                BigDecimal minimumQuantity, BigDecimal quantityStep, List<PriceStep> priceSteps,
                                TrailingLimits absoluteTrailing, TrailingLimits percentTrailing,
                                boolean followUpOrders) {
    public enum Source { CONFIRMED, SYNTHETIC, UNKNOWN }

    /**
     * Price increment from {@code from} (inclusive) upwards until the next step; a list of steps
     * models tick-size tables where the increment grows with the price.
     */
    public record PriceStep(BigDecimal from, BigDecimal tick) {
        public PriceStep {
            Objects.requireNonNull(from, "from");
            if (tick == null || tick.signum() <= 0) throw new IllegalArgumentException("tick must be positive.");
        }
    }

    /** Allowed range and increment of a trailing distance; {@code step} may be null when unrestricted. */
    public record TrailingLimits(BigDecimal minimum, BigDecimal maximum, BigDecimal step) {
        public TrailingLimits {
            if (minimum != null && maximum != null && minimum.compareTo(maximum) > 0) {
                throw new IllegalArgumentException("minimum must not exceed maximum.");
            }
            if (step != null && step.signum() <= 0) throw new IllegalArgumentException("step must be positive.");
        }
    }

    public OrderCapabilities {
        Objects.requireNonNull(source, "source");
        note = note == null ? "" : note;
        types = copy(types, OrderDraft.Type.class);
        validities = copy(validities, OrderDraft.Validity.class);
        restrictions = copy(restrictions, OrderDraft.Restriction.class);
        priceSteps = priceSteps == null ? List.of()
                : priceSteps.stream().sorted(Comparator.comparing(PriceStep::from)).toList();
        if (minimumQuantity != null && minimumQuantity.signum() <= 0) {
            throw new IllegalArgumentException("minimumQuantity must be positive.");
        }
        if (quantityStep != null && quantityStep.signum() <= 0) throw new IllegalArgumentException("quantityStep must be positive.");
        if (source == Source.UNKNOWN && !types.isEmpty()) {
            throw new IllegalArgumentException("Unknown capabilities cannot list order types.");
        }
        if (types.contains(OrderDraft.Type.TRAILING_STOP) && absoluteTrailing == null && percentTrailing == null) {
            throw new IllegalArgumentException("Trailing stops need absolute or percent limits.");
        }
    }

    private static <E extends Enum<E>> Set<E> copy(Set<E> values, Class<E> type) {
        return values == null || values.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(values));
    }

    /** No confirmed data available; {@code reason} is shown to the user. */
    public static OrderCapabilities unknown(String reason) {
        return new OrderCapabilities(Source.UNKNOWN, reason, Set.of(), Set.of(), Set.of(), null, null,
                List.of(), null, null, false);
    }

    public boolean known() { return source != Source.UNKNOWN; }

    public boolean supports(OrderDraft.Type type) { return types.contains(type); }

    public boolean supports(OrderDraft.Validity validity) { return validities.contains(validity); }

    /** {@link OrderDraft.Restriction#NONE} is always possible once the venue accepts orders. */
    public boolean supports(OrderDraft.Restriction restriction) {
        return restriction == OrderDraft.Restriction.NONE || restrictions.contains(restriction);
    }

    public boolean supports(TrailingOffset.Unit unit) { return trailingLimits(unit).isPresent(); }

    public Optional<TrailingLimits> trailingLimits(TrailingOffset.Unit unit) {
        return Optional.ofNullable(unit == TrailingOffset.Unit.ABSOLUTE ? absoluteTrailing : percentTrailing);
    }

    /** Tick size that applies at {@code price}, if the venue publishes one. */
    public Optional<BigDecimal> tickAt(BigDecimal price) {
        if (price == null) return Optional.empty();
        BigDecimal tick = null;
        for (PriceStep step : priceSteps) {
            if (price.compareTo(step.from()) >= 0) tick = step.tick();
        }
        return Optional.ofNullable(tick);
    }
}
