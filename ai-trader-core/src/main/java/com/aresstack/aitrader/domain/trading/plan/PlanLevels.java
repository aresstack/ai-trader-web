package com.aresstack.aitrader.domain.trading.plan;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * Where a plan buys, gives up and takes its gain, and for how much. The three prices are always those of the
 * share or index itself, also when a warrant on it is bought: that is the chart one plans in.
 *
 * @param entry     price it is bought at
 * @param stop      price at which the idea was wrong and everything is sold; below the entry
 * @param target    price at which the gain is taken; above the entry
 * @param currency  currency of the three prices, e.g. {@code USD}
 * @param listingId venue they were read at; empty when it does not matter
 * @param maxLoss   most money the sale at the stop may cost, fees included; {@code null} when it was not said
 * @param quantity  pieces of the chosen product, or of the share without one; {@code null} while it is not worked out
 */
public record PlanLevels(BigDecimal entry, BigDecimal stop, BigDecimal target, String currency, String listingId,
                         Money maxLoss, BigDecimal quantity) {
    public PlanLevels {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(stop, "stop");
        Objects.requireNonNull(target, "target");
        if (stop.signum() <= 0) throw new IllegalArgumentException("Der Stopp muss über null liegen.");
        if (stop.compareTo(entry) >= 0) throw new IllegalArgumentException("Der Stopp muss unter dem Einstieg liegen.");
        if (target.compareTo(entry) <= 0) throw new IllegalArgumentException("Das Ziel muss über dem Einstieg liegen.");
        currency = currency == null ? "" : currency;
        listingId = listingId == null ? "" : listingId;
        if (maxLoss != null && maxLoss.signum() <= 0) throw new IllegalArgumentException("Das Risiko muss über null liegen.");
        if (quantity != null && quantity.signum() <= 0) quantity = null;
    }

    public Optional<BigDecimal> pieces() {
        return Optional.ofNullable(quantity);
    }

    /** What the share may gain for every unit it may lose, e.g. 2 for a target twice as far away as the stop. */
    public double chancePerRisk() {
        return target.subtract(entry).doubleValue() / entry.subtract(stop).doubleValue();
    }

    public PlanLevels withEntry(BigDecimal price) {
        return new PlanLevels(price, stop, target, currency, listingId, maxLoss, quantity);
    }

    public PlanLevels withStop(BigDecimal price) {
        return new PlanLevels(entry, price, target, currency, listingId, maxLoss, quantity);
    }

    public PlanLevels withTarget(BigDecimal price) {
        return new PlanLevels(entry, stop, price, currency, listingId, maxLoss, quantity);
    }

    public PlanLevels withQuantity(BigDecimal pieces) {
        return new PlanLevels(entry, stop, target, currency, listingId, maxLoss, pieces);
    }
}
