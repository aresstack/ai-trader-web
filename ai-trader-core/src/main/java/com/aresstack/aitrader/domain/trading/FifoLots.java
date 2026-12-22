package com.aresstack.aitrader.domain.trading;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * First-in-first-out purchase lots of one instrument in one account. Buys append a lot with its
 * full cost (purchase costs included once); a sale consumes the oldest lots and reports which
 * lot paid for which pieces. Cost is split pro rata by quantity and the last piece of a lot takes
 * the remainder, so no cent is lost or invented.
 *
 * <p>The one FIFO implementation: cost planning, imported history and simulations all use it.
 * Not thread-safe; build one per account and instrument.
 */
public final class FifoLots {
    /**
     * One purchase that still has open pieces.
     *
     * @param reference caller's key of the purchase, e.g. an execution or import row id
     * @param time      purchase time; {@code null} when unknown
     * @param quantity  pieces still open
     * @param cost      cost of the open pieces, purchase costs included
     */
    public record Lot(String reference, Instant time, BigDecimal quantity, BigDecimal cost) {
        /** Cost per open piece; for display, not for further arithmetic. */
        public BigDecimal unitCost() {
            return cost.divide(quantity, MathContext.DECIMAL64);
        }
    }

    /** The pieces of one lot that one sale consumed, with their share of the lot's cost. */
    public record Match(String lotReference, String saleReference, BigDecimal quantity, BigDecimal cost) {
    }

    /** Result of one sale: the matches oldest first and the cost basis of everything sold. */
    public record Sale(String reference, BigDecimal quantity, BigDecimal costBasis, List<Match> matches) {
        public Sale {
            matches = List.copyOf(matches);
        }
    }

    /** More pieces sold than the lots hold: the history is incomplete or the sale would oversell. */
    public static final class InsufficientLotsException extends RuntimeException {
        private final BigDecimal missing;

        public InsufficientLotsException(BigDecimal missing) {
            super("Sale exceeds the open lots by " + missing.toPlainString() + " pieces.");
            this.missing = missing;
        }

        public BigDecimal missing() {
            return missing;
        }
    }

    private final Deque<Lot> lots = new ArrayDeque<>();

    /** Append a purchase. {@code totalCost} is price times quantity plus the purchase costs. */
    public void buy(String reference, Instant time, BigDecimal quantity, BigDecimal totalCost) {
        Objects.requireNonNull(reference, "reference");
        if (quantity == null || quantity.signum() <= 0) throw new IllegalArgumentException("Quantity must be positive.");
        Objects.requireNonNull(totalCost, "totalCost");
        lots.addLast(new Lot(reference, time, quantity, totalCost));
    }

    /** Consume the oldest lots. Nothing changes when the lots do not cover the quantity. */
    public Sale sell(String reference, BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) throw new IllegalArgumentException("Quantity must be positive.");
        BigDecimal open = openQuantity();
        if (quantity.compareTo(open) > 0) throw new InsufficientLotsException(quantity.subtract(open));
        List<Match> matches = new ArrayList<>();
        BigDecimal remaining = quantity;
        BigDecimal basis = BigDecimal.ZERO;
        while (remaining.signum() > 0) {
            Lot lot = lots.removeFirst();
            if (lot.quantity().compareTo(remaining) <= 0) {
                matches.add(new Match(lot.reference(), reference, lot.quantity(), lot.cost()));
                basis = basis.add(lot.cost());
                remaining = remaining.subtract(lot.quantity());
            } else {
                BigDecimal share = lot.cost().multiply(remaining).divide(lot.quantity(), MathContext.DECIMAL64);
                matches.add(new Match(lot.reference(), reference, remaining, share));
                basis = basis.add(share);
                lots.addFirst(new Lot(lot.reference(), lot.time(), lot.quantity().subtract(remaining), lot.cost().subtract(share)));
                remaining = BigDecimal.ZERO;
            }
        }
        return new Sale(reference, quantity, basis, matches);
    }

    /** Open lots, oldest first. */
    public List<Lot> openLots() {
        return List.copyOf(lots);
    }

    public BigDecimal openQuantity() {
        return lots.stream().map(Lot::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Cost basis of all open pieces. */
    public BigDecimal openCost() {
        return lots.stream().map(Lot::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public boolean isEmpty() {
        return lots.isEmpty();
    }
}
