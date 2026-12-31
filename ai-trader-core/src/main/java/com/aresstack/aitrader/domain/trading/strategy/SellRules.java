package com.aresstack.aitrader.domain.trading.strategy;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * When a purchase is sold again, whichever of the ways out comes first. All prices are those of the share, also when a
 * warrant on it is bought.
 *
 * @param ownWay whether the strategy sells as it says itself
 * @param stop   so many percent below the purchase price; 0 for no stop
 * @param target so many percent above it; 0 for no target
 * @param days   trading days it is held at most; 0 for as long as it takes
 */
public record SellRules(boolean ownWay, double stop, double target, int days) {
    /** The strategy decides alone. */
    public static final SellRules OWN = new SellRules(true, 0, 0, 0);

    /** What a user can change about it. The own way of the strategy is on (1) or off (0). */
    public enum Limit { STOP, TARGET, DAYS, OWN_WAY }

    public SellRules {
        if (!(stop >= 0) || stop >= 100 || !(target >= 0) || target > 10_000 || days < 0) {
            throw new IllegalArgumentException("No rule for selling: stop " + stop + ", target " + target + ", days " + days);
        }
    }

    public double value(Limit limit) {
        return switch (limit) {
            case STOP -> stop;
            case TARGET -> target;
            case DAYS -> days;
            case OWN_WAY -> ownWay ? 1 : 0;
        };
    }

    public SellRules with(Limit limit, double value) {
        return switch (limit) {
            case STOP -> new SellRules(ownWay, value, target, days);
            case TARGET -> new SellRules(ownWay, stop, value, days);
            case DAYS -> new SellRules(ownWay, stop, target, (int) Math.round(value));
            case OWN_WAY -> new SellRules(value > 0, stop, target, days);
        };
    }

    /** Whether nothing ever sells. */
    public boolean never() {
        return !ownWay && stop == 0 && target == 0 && days == 0;
    }

    /** What is worth trying: far enough apart to make a difference, and always with the value in use. */
    public List<Double> choices(Limit limit) {
        if (limit == Limit.OWN_WAY) return List.of(1.0, 0.0);
        TreeSet<Double> choices = new TreeSet<>(switch (limit) {
            case STOP -> List.of(0.0, 3.0, 5.0, 8.0, 12.0, 20.0);
            case TARGET -> List.of(0.0, 5.0, 10.0, 15.0, 25.0, 40.0);
            default -> List.of(0.0, 5.0, 10.0, 20.0, 60.0, 120.0);
        });
        choices.add(value(limit));
        return new ArrayList<>(choices);
    }
}
