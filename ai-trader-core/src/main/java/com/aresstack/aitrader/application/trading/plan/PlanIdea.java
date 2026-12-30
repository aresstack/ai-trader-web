package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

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
 */
public record PlanIdea(Kind kind, String text, String source, Instant at, Prices prices, StrategySpec entry, List<StrategySpec> exits) {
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

    /** Prices of the share in the currency of its home market. */
    public record Prices(BigDecimal entry, BigDecimal stop, BigDecimal target, String currency) {
    }

    public PlanIdea {
        Objects.requireNonNull(kind, "kind");
        text = text == null ? "" : text.strip();
        if (text.isEmpty()) throw new IllegalArgumentException("An idea needs its sentence.");
        source = source == null ? "" : source.strip();
        exits = exits == null ? List.of() : List.copyOf(exits);
    }

    static PlanIdea of(Kind kind, String text, String source, Instant at) {
        return new PlanIdea(kind, text, source, at, null, null, List.of());
    }
}
