package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * What someone expects of an underlying, in their own words: where the price goes, by when, how
 * much money they put in and how much of it they are ready to lose if it goes wrong.
 *
 * @param target  price of the underlying they expect; for {@link View#SIDEWAYS} the price around which it stays
 * @param days    calendar days until then
 * @param stake   most money to put in
 * @param maxLoss most money to lose when the price goes {@value #BAD_CASE_PERCENT} % the wrong way; {@code null} for the whole stake
 */
public record Expectation(View view, BigDecimal target, int days, Money stake, Money maxLoss) {
    /** How far the price goes the wrong way in the bad case every product is measured by. */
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
