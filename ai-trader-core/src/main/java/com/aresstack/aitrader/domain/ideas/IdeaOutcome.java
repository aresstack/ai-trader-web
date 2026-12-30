package com.aresstack.aitrader.domain.ideas;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * What became of an idea, or how it stands while it runs.
 *
 * @param day        the trading day it ended on, or the newest day it was followed to
 * @param price      the price of that day it is measured at
 * @param percent    gain or loss since the entry, before costs
 * @param afterCosts the same after buying and selling
 * @param market     what the market did in the same time, in percent; {@code null} when no comparison was there
 * @param sessions   trading days since the entry
 */
public record IdeaOutcome(State state, LocalDate day, BigDecimal price, double percent, double afterCosts, Double market, int sessions) {
    public enum State {
        OPEN("läuft"),
        TARGET("Ziel erreicht"),
        STOP("Stopp erreicht"),
        EXPIRED("Zeit abgelaufen");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public boolean closed() {
            return this != OPEN;
        }
    }

    public IdeaOutcome {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(price, "price");
    }

    /** An idea nothing has happened to yet. */
    public static IdeaOutcome fresh(TradeIdea idea) {
        return new IdeaOutcome(State.OPEN, idea.session(), idea.levels().entry(), 0, 0, null, 0);
    }

    public boolean closed() {
        return state.closed();
    }

    /** How much better than the market, in percentage points; empty without a comparison. */
    public java.util.OptionalDouble againstMarket() {
        return market == null ? java.util.OptionalDouble.empty() : java.util.OptionalDouble.of(afterCosts - market);
    }
}
