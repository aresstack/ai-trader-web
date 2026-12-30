package com.aresstack.aitrader.domain.ideas;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * A position of the user as the ideas look at it.
 *
 * @param security    the share whose price decides; for a derivative its underlying
 * @param product     name of what is actually held when it is not the share itself; empty for a share
 * @param quantity    pieces held
 * @param gainPercent gain or loss of the position itself since the purchase; {@code null} when unknown
 * @param stop        the stop the user set, in the currency of {@code security}; {@code null} for none
 * @param target      the target the user set, in the currency of {@code security}; {@code null} for none
 * @param since       day of the purchase; {@code null} when unknown
 * @param practice    whether it is held in a practice account
 * @param depot       name of the account; empty when there is only one
 * @param needs       how much time and movement a warrant or certificate still needs; {@code null} for a share and
 *                    while nothing is known
 * @param price       newest price of {@code security} known where the position was read, in its currency; {@code null}
 *                    when only the daily prices are known
 */
public record HeldPosition(IdeaSecurity security, String product, BigDecimal quantity, Double gainPercent, BigDecimal stop,
                           BigDecimal target, LocalDate since, boolean practice, String depot, HeldProduct needs, BigDecimal price) {
    public HeldPosition {
        Objects.requireNonNull(security, "security");
        product = product == null ? "" : product.strip();
        depot = depot == null ? "" : depot.strip();
    }

    /** A position in a share, or in a product nothing more is known about. */
    public HeldPosition(IdeaSecurity security, String product, BigDecimal quantity, Double gainPercent, BigDecimal stop, BigDecimal target,
                        LocalDate since, boolean practice, String depot) {
        this(security, product, quantity, gainPercent, stop, target, since, practice, depot, null, null);
    }

    /** The same position at a newer price of its share. */
    public HeldPosition at(BigDecimal now) {
        return new HeldPosition(security, product, quantity, gainPercent, stop, target, since, practice, depot, needs, now);
    }

    public boolean derivative() {
        return !product.isEmpty();
    }

    /** What the user calls it. */
    public String label() {
        return product.isEmpty() ? security.name() : product;
    }
}
