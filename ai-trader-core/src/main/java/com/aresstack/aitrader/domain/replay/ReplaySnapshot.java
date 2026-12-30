package com.aresstack.aitrader.domain.replay;

import java.util.List;

/**
 * Everything of a case that can be seen right now, and nothing else: windows and advisors get
 * this, never the case. While it runs there is no name, no date and no later price in it.
 *
 * @param bars     the days up to today, oldest first; all days of the case once it is over
 * @param today    the last day the user went through: 0 is the day asked about
 * @param days     how many days the case goes on after the day asked about
 * @param span     how many days up to the day asked about the question is about; 0 for no mark
 * @param level    a price to look at, e.g. the old high; NaN without one
 * @param chosen   id of the answer the user gave; empty before and where there are none
 * @param position the share the user holds or held; null without a purchase
 * @param stop     the stop, before the purchase a proposal; NaN where none is used
 * @param target   the target, likewise
 * @param stake    what is at stake, in euros and percent; null where nothing is bought
 * @param event    what the latest day brought that is worth a look; empty for an ordinary day
 * @param reveal   what was hidden; null until the case is over
 */
public record ReplaySnapshot(ReplayExercise exercise, ReplaySession.Phase phase, List<SeenBar> bars, int today, int days, int span,
                             double level, List<ReplayChoice> choices, String chosen, Position position, double stop, double target,
                             Stake stake, String event, ReplayReveal reveal) {
    /**
     * A share bought and what it is worth at today's close, fees included.
     *
     * @param risk the result as a multiple of what was risked at the purchase
     */
    public record Position(int day, double entry, double firstStop, double percent, double risk) {
    }

    /**
     * What a trade puts at stake, bought at the entry or, before that, at today's close.
     *
     * @param amount   what is bought for, in euros
     * @param atStop   what is left when the stop is reached, in percent of the amount after fees; NaN without a stop
     * @param atTarget the same for the target
     */
    public record Stake(double amount, double atStop, double atTarget) {
        /** A share of the amount in euros. */
        public double euros(double percent) {
            return amount * percent / 100;
        }

        /** How many times the possible loss the possible gain is; NaN where there is no such pair. */
        public double reward() {
            return atStop < 0 && atTarget > 0 ? atTarget / -atStop : Double.NaN;
        }
    }

    public ReplaySnapshot {
        bars = List.copyOf(bars);
        choices = List.copyOf(choices);
        chosen = chosen == null ? "" : chosen;
        event = event == null ? "" : event;
    }

    public boolean over() {
        return phase == ReplaySession.Phase.OVER;
    }

    /** The newest bar the user has gone through. */
    public SeenBar now() {
        return bars.get(Math.min(bars.size() - 1, first(today)));
    }

    /** Position of a day in {@link #bars()}. */
    public int first(int day) {
        return day - bars.get(0).day();
    }
}
