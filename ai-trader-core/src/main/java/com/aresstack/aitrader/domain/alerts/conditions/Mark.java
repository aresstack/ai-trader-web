package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.Distance;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Remembers on which side of a mark the price was, so that only a change of sides counts: a price that jumps
 * over the mark goes off like one that touches it, and one that was beyond it from the start does not. Works for
 * any value with a mark, also for an indicator and its line.
 */
public final class Mark {
    private static final String SIDE = "side", ABOVE = "above", BELOW = "below";
    /** It has gone off, and the price has not left its mark yet. */
    static final String DONE = "done";
    /** How far it still is while one for every time does not count again yet. */
    static final String TOLD = "schon gemeldet";
    /**
     * After going off, an alarm for every time counts again only when the price has left the mark by this share.
     * Otherwise a price that swings around its mark would report itself every second.
     */
    static final double AWAY = 0.002;

    public enum Way { UP, DOWN, EITHER }

    /**
     * @param crossed the price has come to the mark or beyond it, in the wanted way
     * @param up      it came from below
     */
    public record Step(boolean crossed, boolean up, AlertMemory memory) {
    }

    private Mark() {
    }

    public static Step step(AlertMemory memory, BigDecimal price, BigDecimal mark, Way way) {
        return step(memory, price, mark, way, mark.doubleValue() * AWAY);
    }

    /** @param away so far the value has to leave its mark before an alarm for every time counts again */
    public static Step step(AlertMemory memory, BigDecimal price, BigDecimal mark, Way way, double away) {
        int side = Integer.signum(price.compareTo(mark));
        String before = memory.get(SIDE).orElse("");
        if (before.equals(DONE)) {
            boolean left = Math.abs(price.doubleValue() - mark.doubleValue()) >= away
                    && (way == Way.EITHER || side == (way == Way.DOWN ? 1 : -1));
            return new Step(false, false, left ? on(memory, side) : memory);
        }
        boolean down = before.equals(ABOVE) && side <= 0, up = before.equals(BELOW) && side >= 0;
        boolean crossed = switch (way) {
            case UP -> up;
            case DOWN -> down;
            case EITHER -> up || down;
        };
        if (crossed) return new Step(true, up, memory.with(SIDE, DONE));
        return new Step(false, false, side == 0 ? memory : on(memory, side));
    }

    /** Whether the price is already where the alarm waits for it to go; it then has to come back first. */
    public static boolean beyond(BigDecimal price, BigDecimal mark, Way way) {
        int side = Integer.signum(price.compareTo(mark));
        return way == Way.UP ? side >= 0 : way == Way.DOWN && side <= 0;
    }

    /** The way that is left; beyond its mark already, the price has to come back first, and no number says how far that is. */
    public static Optional<Distance> distance(BigDecimal price, BigDecimal mark, Way way) {
        Optional<Distance> distance = Distance.of(price, mark);
        return !beyond(price, mark, way) ? distance : distance.map(left -> new Distance(left.percent(), way == Way.UP ? "schon darüber" : "schon darunter"));
    }

    /** What to tell whoever sets an alarm on a mark the price is beyond already; empty when it is not. */
    public static String already(BigDecimal price, BigDecimal mark, Way way) {
        return !beyond(price, mark, way) ? "" : way == Way.DOWN ? "Der Kurs steht schon darunter. Es zählt, sobald er von oben wiederkommt."
                : "Der Kurs steht schon darüber. Es zählt, sobald er von unten wiederkommt.";
    }

    /** On which side the price was when the alarm was set, unless a later price has told already. */
    public static AlertMemory since(AlertMemory memory, BigDecimal set, BigDecimal mark) {
        int side = set == null ? 0 : set.compareTo(mark);
        return side == 0 || memory.get(SIDE).isPresent() ? memory : on(memory, side);
    }

    /** Forgets the side, e.g. because the mark was moved or a new day has begun. */
    public static AlertMemory forget(AlertMemory memory) {
        return memory.with(SIDE, null);
    }

    /** Counts the price as not there yet, wherever it was: at the start of a day every change is zero. */
    static AlertMemory fresh(AlertMemory memory, Way way) {
        return memory.with(SIDE, way == Way.DOWN ? ABOVE : BELOW);
    }

    private static AlertMemory on(AlertMemory memory, int side) {
        return memory.with(SIDE, side > 0 ? ABOVE : BELOW);
    }
}
