package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.alerts.AlertMemory;

import java.math.BigDecimal;

/**
 * Remembers on which side of a mark the price was, so that only a change of sides counts: a price that jumps
 * over the mark goes off like one that touches it, and one that was beyond it from the start does not.
 */
final class Mark {
    private static final String SIDE = "side", ABOVE = "above", BELOW = "below", DONE = "done";
    /**
     * After going off, an alarm for every time counts again only when the price has left the mark by this share.
     * Otherwise a price that swings around its mark would report itself every second.
     */
    static final double AWAY = 0.002;

    enum Way { UP, DOWN, EITHER }

    /** @param crossed the price has come to the mark or beyond it, in the wanted way */
    record Step(boolean crossed, AlertMemory memory) {
    }

    private Mark() {
    }

    static Step step(AlertMemory memory, BigDecimal price, BigDecimal mark, Way way) {
        int side = Integer.signum(price.compareTo(mark));
        String before = memory.get(SIDE).orElse("");
        if (before.equals(DONE)) {
            boolean left = Math.abs(price.doubleValue() / mark.doubleValue() - 1) >= AWAY
                    && (way == Way.EITHER || side == (way == Way.DOWN ? 1 : -1));
            return new Step(false, left ? on(memory, side) : memory);
        }
        boolean down = before.equals(ABOVE) && side <= 0, up = before.equals(BELOW) && side >= 0;
        boolean crossed = switch (way) {
            case UP -> up;
            case DOWN -> down;
            case EITHER -> up || down;
        };
        if (crossed) return new Step(true, memory.with(SIDE, DONE));
        return new Step(false, side == 0 ? memory : on(memory, side));
    }

    /** Whether the price is already where the alarm waits for it to go; it then has to come back first. */
    static boolean beyond(BigDecimal price, BigDecimal mark, Way way) {
        int side = Integer.signum(price.compareTo(mark));
        return way == Way.UP ? side >= 0 : way == Way.DOWN && side <= 0;
    }

    /** On which side the price was when the alarm was set, unless a later price has told already. */
    static AlertMemory since(AlertMemory memory, BigDecimal set, BigDecimal mark) {
        int side = set == null ? 0 : set.compareTo(mark);
        return side == 0 || memory.get(SIDE).isPresent() ? memory : on(memory, side);
    }

    /** Forgets the side, e.g. because the mark was moved or a new day has begun. */
    static AlertMemory forget(AlertMemory memory) {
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
