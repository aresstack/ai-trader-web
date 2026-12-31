package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition.Side;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * The price a user waits for, e.g. to buy a share that has fallen. It belongs to the security, whatever list that stands on.
 *
 * @param key      the security, see {@link Watched#key()}
 * @param name     its name at the time, for messages
 * @param currency what the price is in; a price in another currency is never held against it
 * @param from     the price at the moment the wish was noted down, which says from which side it will be reached; null while
 *                 none was known
 * @param set      when that was
 */
public record WishPrice(String key, String name, BigDecimal price, String currency, BigDecimal from, Instant set) {
    public WishPrice {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(set, "set");
        if (price.signum() <= 0) throw new IllegalArgumentException("Der Wunschkurs muss größer als null sein.");
        name = name == null ? "" : name.strip();
        currency = currency == null ? "" : currency.strip();
    }

    /** E.g. "38,50 €". */
    public String text() {
        return AlertText.price(price, currency);
    }

    public boolean in(String other) {
        return currency.equalsIgnoreCase(other == null ? "" : other.strip());
    }

    /**
     * From which side the price comes to it. Whoever wishes for the very price of the moment wants to buy there or below.
     *
     * @param otherwise decides when no price was known at the beginning; may be null, then either side is possible
     */
    public Side side(BigDecimal otherwise) {
        BigDecimal start = from == null ? otherwise : from;
        return start == null ? Side.REACHED : price.compareTo(start) > 0 ? Side.ABOVE : Side.BELOW;
    }

    /** Whether a price is there or beyond it. */
    boolean reached(BigDecimal now, Side side) {
        int where = now.compareTo(price);
        return switch (side) {
            case BELOW -> where <= 0;
            case ABOVE -> where >= 0;
            case REACHED -> where == 0;
        };
    }

    /** How far a price has to go, in percent of it; negative when it has to fall. */
    double way(BigDecimal now) {
        return (price.doubleValue() / now.doubleValue() - 1) * 100;
    }
}
