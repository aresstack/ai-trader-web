package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * What someone expects of an underlying, in their own words: where the price goes, by when, how
 * much money they put in and how much of it they are ready to lose if it goes wrong.
 *
 * @param target  price of the underlying they expect; for {@link View#SIDEWAYS} the price around which it stays
 * @param days    calendar days until then
 * @param stake   most money to put in
 * @param maxLoss most money to lose in the bad case: at the stop, or without one when the price goes
 *                {@value #BAD_CASE_PERCENT} % the wrong way; {@code null} for the whole stake
 * @param stop    price of the underlying at which they were wrong and sell; {@code null} for none
 */
public record Expectation(View view, BigDecimal target, int days, Money stake, Money maxLoss, BigDecimal stop) {
    /** How far the price goes the wrong way in the bad case of an expectation without a stop. */
    public static final int BAD_CASE_PERCENT = 10;

    public enum View {
        RISES("steigt"), FALLS("fällt"), SIDEWAYS("seitwärts");

        private final String label;

        View(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public Expectation {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(stake, "stake");
        if (target.signum() <= 0) throw new IllegalArgumentException("Das Kursziel muss über null liegen.");
        if (days < 1) throw new IllegalArgumentException("Der Tag muss in der Zukunft liegen.");
        if (stake.signum() <= 0) throw new IllegalArgumentException("Der Einsatz muss über null liegen.");
        if (maxLoss != null && maxLoss.signum() <= 0) maxLoss = null;
        if (maxLoss != null && maxLoss.compareTo(stake) > 0) maxLoss = stake;
        if (stop != null && stop.signum() <= 0) stop = null;
        if (stop != null && view == View.RISES && stop.compareTo(target) >= 0) throw new IllegalArgumentException("Der Stopp muss unter dem Kursziel liegen.");
        if (stop != null && view == View.FALLS && stop.compareTo(target) <= 0) throw new IllegalArgumentException("Der Stopp muss über dem Kursziel liegen.");
    }

    /** Without a stop. */
    public Expectation(View view, BigDecimal target, int days, Money stake, Money maxLoss) {
        this(view, target, days, stake, maxLoss, null);
    }

    public Optional<BigDecimal> stopPrice() {
        return Optional.ofNullable(stop);
    }

    public Expectation withTarget(BigDecimal other) {
        return new Expectation(view, other, days, stake, maxLoss, stop);
    }

    public Expectation withDays(int other) {
        return new Expectation(view, target, other, stake, maxLoss, stop);
    }

    public Expectation withMoney(Money otherStake, Money otherMaxLoss) {
        return new Expectation(view, target, days, otherStake, otherMaxLoss, stop);
    }

    public Expectation withStop(BigDecimal other) {
        return new Expectation(view, target, days, stake, maxLoss, other);
    }

    /** The most money the bad case may cost. */
    public Money lossLimit() {
        return maxLoss == null ? stake : maxLoss;
    }

    /** Expected change in percent of a price now. */
    public double changePercent(double price) {
        return price <= 0 ? 0 : (target.doubleValue() / price - 1) * 100;
    }
}
