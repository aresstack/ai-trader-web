package com.aresstack.aitrader.application.trading.position;

import java.math.BigDecimal;
import java.util.OptionalDouble;

/**
 * Where a position stands between the price at which the user gives it up and the one at which they take the gain. For a
 * warrant or a certificate these are prices of the share behind it, as far as that can be told: the share decides.
 *
 * @param stop       where the user gives the position up; {@code null} when nothing says so
 * @param now        price now; {@code null} when unknown
 * @param target     where the user takes the gain; {@code null} when nothing says so
 * @param entry      price at the purchase; {@code null} when unknown
 * @param currency   of all four; "PKT" or empty for points
 * @param rising     whether the position gains when this price rises
 * @param underlying whether these are prices of what moves the position rather than of what is held
 */
public record PositionRange(Mark stop, BigDecimal now, Mark target, BigDecimal entry, String currency, boolean rising, boolean underlying) {
    /** Who says so. */
    public enum Origin {
        PLAN, ALARM, ORDER
    }

    public record Mark(BigDecimal price, Origin origin) {
    }

    public PositionRange {
        currency = currency == null ? "" : currency;
    }

    /** Nothing is known. */
    static PositionRange unknown() {
        return new PositionRange(null, null, null, null, "", true, false);
    }

    /** How far the price may still go the wrong way, in percent of it; not above zero once the stop is reached. */
    public OptionalDouble toStop() {
        return way(stop, !rising);
    }

    /** How far the price still has to go the right way, in percent of it; not above zero once the target is reached. */
    public OptionalDouble toTarget() {
        return way(target, rising);
    }

    /** How far the price is above the mark, or below it, as seen from the price. */
    private OptionalDouble way(Mark mark, boolean up) {
        if (mark == null || now == null || now.signum() <= 0) return OptionalDouble.empty();
        double percent = (mark.price().doubleValue() / now.doubleValue() - 1) * 100;
        return OptionalDouble.of(up ? percent : -percent);
    }

    public boolean stopped() {
        OptionalDouble way = toStop();
        return way.isPresent() && way.getAsDouble() <= 0;
    }

    public boolean reached() {
        OptionalDouble way = toTarget();
        return way.isPresent() && way.getAsDouble() <= 0;
    }
}
