package com.aresstack.aitrader.domain.trading.strategy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One buying strategy checked against the past of one security: what it says today, every purchase
 * it would have made and what became of the money.
 *
 * @param spec     the strategy with the settings it was checked with
 * @param state    what it says at the last finished bar
 * @param since    moment of the signal behind the state; {@code null} without one
 * @param price    price at that moment; {@code null} without one
 * @param reason   what the rule saw when it says to buy now; empty in every other state
 * @param note     why it was not checked, or what limits the check; empty when nothing does
 * @param sellRule how the check sells again, in one sentence
 * @param trades   oldest first; at most the last one is open
 * @param result   in percent of the starting money, after costs, everything put in each time
 * @param setback  largest fall from a high on the way, in percent, as a positive number
 * @param invested share of the trading days on which something was held, in percent
 * @param halves   how it did against holding in each half of the period
 */
public record StrategyTrial(StrategyDefinition strategy, StrategySpec spec, State state, Instant since, BigDecimal price, String reason,
                            String note, String sellRule, List<ReviewTrade> trades, double result, double setback, double invested,
                            Halves halves) {
    /** Fewer finished purchases than this prove nothing. */
    public static final int FEW = 10;

    /**
     * How far the strategy was ahead of holding in each half of the period, in percentage points. A lead that comes from
     * one of them only was luck, or belongs to a time that is over.
     */
    public record Halves(double first, double second) {
        public static final Halves NONE = new Halves(0, 0);
    }

    public enum State {
        /** The last finished bar gave a buy signal. */
        BUY,
        /** Bought earlier and nothing has said to sell since. */
        HOLD,
        /** The last finished bar said to sell what was bought earlier. */
        SELL,
        /** Nothing bought and no signal. */
        WAIT,
        /** Not checked; {@link StrategyTrial#note()} says why. */
        NOT_CHECKED
    }

    public StrategyTrial {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(state, "state");
        reason = reason == null ? "" : reason;
        note = note == null ? "" : note;
        sellRule = sellRule == null ? "" : sellRule;
        trades = trades == null ? List.of() : List.copyOf(trades);
        halves = halves == null ? Halves.NONE : halves;
    }

    public static StrategyTrial notChecked(StrategyDefinition strategy, StrategySpec spec, String reason) {
        return new StrategyTrial(strategy, spec, State.NOT_CHECKED, null, null, "", reason, "", List.of(), 0, 0, 0, Halves.NONE);
    }

    /** Whether there is a past to look at; false for a strategy that needs a plan or more bars than there are. */
    public boolean checked() {
        return state != State.NOT_CHECKED && spec != null && !sellRule.isEmpty();
    }

    /** Purchases that were sold again. */
    public int closed() {
        return (int) trades.stream().filter(trade -> !trade.open()).count();
    }

    /** Whether there were enough finished purchases to judge by. */
    public boolean enough() {
        return closed() >= FEW;
    }

    /** Purchases that were sold with a gain after costs. */
    public int won() {
        return (int) trades.stream().filter(trade -> !trade.open() && trade.won()).count();
    }

    public Optional<ReviewTrade> open() {
        return trades.isEmpty() || !trades.get(trades.size() - 1).open() ? Optional.empty() : Optional.of(trades.get(trades.size() - 1));
    }
}
