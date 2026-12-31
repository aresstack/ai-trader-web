package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.trading.strategy.SellRules;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.TypicalTrade;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * One sentence why a share should rise, offered as the idea of a plan together with what it brings along.
 *
 * @param text   the sentence that goes into the plan
 * @param source where it comes from, e.g. the publisher of a report; empty when the kind says it all
 * @param at     when that was; {@code null} when it is simply true now
 * @param prices entry, stop and target it was thought up with; {@code null} without
 * @param entry  strategy that says to buy; {@code null} for none
 * @param exits  strategies that go with it to get out again
 * @param usual  how purchases of that strategy usually went here, for stop, target and holding time; {@code null} when unknown
 * @param days   trading days it is meant to take; 0 when it does not say
 * @param rules  stop, target and holding time the user has tried out for that strategy; {@code null} without
 */
public record PlanIdea(Kind kind, String text, String source, Instant at, Prices prices, StrategySpec entry, List<StrategySpec> exits, TypicalTrade usual, int days,
                       SellRules rules) {
    public enum Kind {
        TRADE_IDEA("Handelsidee"), PULLBACK("Rücksetzer"), STRATEGY("Kaufsignal"), COURSE("Kursverlauf"), NEWS("Nachricht");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Prices of the share in this currency, which a plan takes over when it is its own. */
    public record Prices(BigDecimal entry, BigDecimal stop, BigDecimal target, String currency) {
    }

    public PlanIdea {
        Objects.requireNonNull(kind, "kind");
        text = text == null ? "" : text.strip();
        if (text.isEmpty()) throw new IllegalArgumentException("An idea needs its sentence.");
        source = source == null ? "" : source.strip();
        exits = exits == null ? List.of() : List.copyOf(exits);
        days = Math.max(0, days);
    }

    public PlanIdea(Kind kind, String text, String source, Instant at, Prices prices, StrategySpec entry, List<StrategySpec> exits, TypicalTrade usual, int days) {
        this(kind, text, source, at, prices, entry, exits, usual, days, null);
    }

    /** An idea that does not say how long it takes. */
    public PlanIdea(Kind kind, String text, String source, Instant at, Prices prices, StrategySpec entry, List<StrategySpec> exits, TypicalTrade usual) {
        this(kind, text, source, at, prices, entry, exits, usual, 0);
    }

    /** An idea that rests on no strategy. */
    public PlanIdea(Kind kind, String text, String source, Instant at, Prices prices) {
        this(kind, text, source, at, prices, null, List.of(), null);
    }

    static PlanIdea of(Kind kind, String text, String source, Instant at) {
        return new PlanIdea(kind, text, source, at, null);
    }
}
