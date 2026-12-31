package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition.Side;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * How a value stands to the price its user waits for. In a list the nearest one is the smallest, and one that is there comes
 * before all others.
 *
 * @param alarm   whether an alarm is set on it
 * @param side    from which side the price comes to it
 * @param percent how far the price has to go, negative when it has to fall; null without a price in the same currency
 * @param reached whether it has got there
 */
public record WishWay(WishPrice wish, boolean alarm, Side side, Double percent, Reached reached) implements Comparable<WishWay> {
    /** Whether the price has come to the wish. */
    public enum Reached {
        NOT_YET,
        /** On the trading day the price is from, and it is there now. */
        TODAY,
        /** On that day, but it has turned round since. */
        TOUCHED,
        /** On an earlier day, and it has stayed there. */
        EARLIER
    }

    static Optional<WishWay> of(Watched value) {
        WishPrice wish = value.own().wish();
        if (wish == null) return Optional.empty();
        BigDecimal last = value.last().filter(price -> price.signum() > 0 && wish.in(value.entry().listing().currency())).orElse(null);
        BigDecimal before = value.price() == null ? null : value.price().previousClose().orElse(null);
        Side side = wish.side(before);
        if (last == null) return Optional.of(new WishWay(wish, value.own().alarm(), side, null, Reached.NOT_YET));
        return Optional.of(new WishWay(wish, value.own().alarm(), side, wish.way(last), reached(value, wish, side, last, before)));
    }

    private static Reached reached(Watched value, WishPrice wish, Side side, BigDecimal last, BigDecimal before) {
        LocalDate day = value.session();
        // What the price did before the wish was noted down does not count.
        boolean older = wish.set().atZone(value.now().getZone()).toLocalDate().isBefore(day);
        if (wish.reached(last, side)) return older && before != null && wish.reached(before, side) ? Reached.EARLIER : Reached.TODAY;
        return older && furthest(value.price(), side).filter(price -> wish.reached(price, side)).isPresent() ? Reached.TOUCHED : Reached.NOT_YET;
    }

    /** The lowest price of the day for a wish that is reached from above, the highest one for the other. */
    static Optional<BigDecimal> furthest(MarketDataSnapshot price, Side side) {
        return switch (side) {
            case BELOW -> price.low();
            case ABOVE -> price.high();
            case REACHED -> Optional.empty();
        };
    }

    public boolean there() {
        return reached == Reached.TODAY || reached == Reached.EARLIER;
    }

    /** How far it still is, as a figure beside a price: "−8,3 %"; empty while no price is known. */
    public String brief() {
        return there() ? "erreicht" : percent == null ? "" : AlertText.signedPercent(percent);
    }

    /** The same in words: "8,3 % tiefer". */
    public String words() {
        if (there() || percent == null) return brief();
        String size = AlertText.percent(percent);
        return size.equals(AlertText.percent(0)) ? "fast erreicht" : size + (percent < 0 ? " tiefer" : " höher");
    }

    private double left() {
        return there() ? 0 : percent == null ? Double.MAX_VALUE : Math.abs(percent);
    }

    @Override public int compareTo(WishWay other) {
        return Double.compare(left(), other.left());
    }
}
