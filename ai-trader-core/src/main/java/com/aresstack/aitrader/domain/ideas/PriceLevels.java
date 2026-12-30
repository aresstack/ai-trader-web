package com.aresstack.aitrader.domain.ideas;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Entry, stop and target of an idea, in the currency of the security's home market. For rising prices the stop
 * lies below the entry and the target above, for falling prices the other way round.
 */
public record PriceLevels(BigDecimal entry, BigDecimal stop, BigDecimal target) {
    public PriceLevels {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(stop, "stop");
        Objects.requireNonNull(target, "target");
        if (entry.signum() <= 0 || stop.signum() <= 0 || target.signum() <= 0) {
            throw new IllegalArgumentException("Entry, stop and target must be positive.");
        }
        boolean rising = stop.compareTo(entry) < 0 && target.compareTo(entry) > 0;
        boolean falling = stop.compareTo(entry) > 0 && target.compareTo(entry) < 0;
        if (!rising && !falling) throw new IllegalArgumentException("Stop and target must lie on different sides of the entry.");
    }

    /** Prices rounded the way the venue quotes them: two decimals, four below one unit. */
    public static PriceLevels of(double entry, double stop, double target) {
        return new PriceLevels(price(entry), price(stop), price(target));
    }

    /** A computed price in the usual number of decimals. */
    public static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(Math.abs(value) < 1 ? 4 : 2, RoundingMode.HALF_UP);
    }

    public IdeaDirection direction() {
        return target.compareTo(entry) > 0 ? IdeaDirection.RISING : IdeaDirection.FALLING;
    }

    /** What is lost when the stop is reached, in percent of the entry. */
    public double riskPercent() {
        return Math.abs(entry.doubleValue() - stop.doubleValue()) / entry.doubleValue() * 100;
    }

    /** What is won when the target is reached, in percent of the entry. */
    public double chancePercent() {
        return Math.abs(target.doubleValue() - entry.doubleValue()) / entry.doubleValue() * 100;
    }

    /** How many times the risk the chance is. */
    public double ratio() {
        return chancePercent() / riskPercent();
    }

    /** The share of cases, in percent, that must reach the target so that nothing is lost before costs. */
    public double neededHitRate() {
        return 100 / (1 + ratio());
    }

    /** Gain or loss at a price, in percent of the entry; positive is a gain also for falling prices. */
    public double resultPercent(BigDecimal price) {
        return (price.doubleValue() - entry.doubleValue()) / entry.doubleValue() * 100 * direction().sign();
    }

    public boolean stopReached(BigDecimal price) {
        return direction() == IdeaDirection.RISING ? price.compareTo(stop) <= 0 : price.compareTo(stop) >= 0;
    }

    public boolean targetReached(BigDecimal price) {
        return direction() == IdeaDirection.RISING ? price.compareTo(target) >= 0 : price.compareTo(target) <= 0;
    }

    /** The same stop and target entered at another price; empty when that price lies beyond one of them. */
    public java.util.Optional<PriceLevels> from(BigDecimal newEntry) {
        if (newEntry == null || newEntry.signum() <= 0 || stopReached(newEntry) || targetReached(newEntry)) return java.util.Optional.empty();
        return java.util.Optional.of(new PriceLevels(newEntry, stop, target));
    }

    /** The entry from which on the chance is {@code ratio} times the risk, with this stop and target. */
    public BigDecimal entryFor(double ratio) {
        return price((target.doubleValue() + ratio * stop.doubleValue()) / (1 + ratio));
    }
}
