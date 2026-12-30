package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.product.ProductSituation.Prices;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Selling a product and buying another one on the same underlying with the money, beside keeping it: what the change
 * costs, what is left on a later day and at which prices of the underlying it pays.
 */
public final class ProductSwitch {
    /** @param assumed whether the tariff names no fee, so that a usual one stands in */
    public record Fees(Money sale, Money purchase, boolean assumed) {
        public Money total() {
            return sale.plus(purchase);
        }
    }

    /**
     * Prices of the underlying at which keeping the old product brings more.
     *
     * @param from null when that is so down to the lowest price
     * @param to   null when that is so up to the highest one
     */
    public record Range(BigDecimal from, BigDecimal to) {
        public boolean contains(BigDecimal price) {
            return (from == null || price.compareTo(from) >= 0) && (to == null || price.compareTo(to) <= 0);
        }
    }

    private static final double LOWEST = 0.3;
    private static final double HIGHEST = 3;
    private static final int STEPS = 240;
    /** Two borders closer than this part of the price come from rounding. */
    private static final double NARROW = 0.005;

    private final ProductSituation old;
    private final ProductSituation next;
    private final Fees fees;

    /**
     * @param old  what is held now
     * @param next the successor in the size the money buys, at its present price
     */
    public ProductSwitch(ProductSituation old, ProductSituation next, Fees fees) {
        this.old = Objects.requireNonNull(old, "old");
        this.next = Objects.requireNonNull(next, "next");
        this.fees = Objects.requireNonNull(fees, "fees");
        if (old.holding().isEmpty() || next.holding().isEmpty()) throw new IllegalArgumentException("Both sides of a change need a number of pieces.");
    }

    public ProductSituation old() {
        return old;
    }

    public ProductSituation next() {
        return next;
    }

    public Fees fees() {
        return fees;
    }

    // ── What it costs ───────────────────────────────────────────

    /** What the purchase loses at once, because the successor costs more than it brings. */
    public Money spread() {
        Prices prices = next.prices();
        BigDecimal between = prices.bid() == null || prices.ask() == null ? BigDecimal.ZERO : prices.ask().subtract(prices.bid()).max(BigDecimal.ZERO);
        return money(between.multiply(pieces()));
    }

    public Money cost() {
        return fees.total().plus(spread());
    }

    /** The cost as a fraction of what the sale brings. */
    public double costShare() {
        double proceeds = proceeds().amount().doubleValue();
        return proceeds <= 0 ? 1 : cost().amount().doubleValue() / proceeds;
    }

    /** What is left of the money, because only whole pieces can be bought. */
    public Money rest() {
        return proceeds().minus(fees.total()).minus(money(next.prices().ask().multiply(pieces())));
    }

    private Money proceeds() {
        return old.value().orElseThrow();
    }

    private BigDecimal pieces() {
        return next.holding().orElseThrow().quantity();
    }

    private Money money(BigDecimal amount) {
        return new Money(amount.setScale(2, RoundingMode.HALF_UP), next.currency());
    }

    // ── Kept or changed ─────────────────────────────────────────

    /** The day both ways are compared on: the last one of the old product, or the furthest its outlook tells of. */
    public LocalDate day() {
        return old.outlookDays().getLast();
    }

    /** Whether there is a later day on which both can be valued. Without one there is a cost, but nothing to compare. */
    public boolean comparable() {
        return day().isAfter(old.today()) && old.underlying().filter(now -> kept(now).isPresent() && changed(now).isPresent()).isPresent();
    }

    /** What the old product brings on that day when the underlying stands at a price. */
    public Optional<Money> kept(BigDecimal underlying) {
        return old.valueAt(underlying, day());
    }

    /** What there is on that day after the change, all its costs paid. */
    public Optional<Money> changed(BigDecimal underlying) {
        return next.valueAt(underlying, day()).map(value -> value.plus(rest()));
    }

    /** At which prices of the underlying keeping brings more on that day; empty when there is no such price. Only for what is {@link #comparable}. */
    public List<Range> keepingBetter() {
        if (!comparable()) return List.of();
        double now = old.underlying().orElseThrow().doubleValue();
        List<Range> ranges = new ArrayList<>();
        double before = now * LOWEST;
        boolean better = better(before);
        // Null while the range reaches down to the lowest price.
        Double from = null;
        for (int step = 1; step <= STEPS; step++) {
            double level = now * LOWEST * Math.pow(HIGHEST / LOWEST, step / (double) STEPS);
            boolean then = better(level);
            if (then != better) {
                double border = border(before, level, better);
                if (then) from = border;
                else if (from == null || border - from > now * NARROW) ranges.add(new Range(price(from), price(border)));
                better = then;
            }
            before = level;
        }
        if (better) ranges.add(new Range(price(from), null));
        return List.copyOf(ranges);
    }

    private boolean better(double level) {
        BigDecimal underlying = BigDecimal.valueOf(level);
        Optional<Money> changed = changed(underlying);
        return changed.isPresent() && kept(underlying).filter(kept -> kept.compareTo(changed.get()) > 0).isPresent();
    }

    /** Where the answer turns between two prices. */
    private double border(double low, double high, boolean atLow) {
        for (int round = 0; round < 30; round++) {
            double middle = (low + high) / 2;
            if (better(middle) == atLow) low = middle;
            else high = middle;
        }
        return high;
    }

    private static BigDecimal price(Double level) {
        return level == null ? null : BigDecimal.valueOf(level).setScale(level < 10 ? 4 : 2, RoundingMode.HALF_UP);
    }
}
