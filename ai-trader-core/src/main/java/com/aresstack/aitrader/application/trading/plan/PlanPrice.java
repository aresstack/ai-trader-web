package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;

import java.math.BigDecimal;

/** One of the three prices of a plan, by the name the user knows it by. */
public enum PlanPrice {
    ENTRY("Einstieg", PriceLines.Kind.ENTRY) {
        @Override public BigDecimal of(PlanLevels levels) {
            return levels.entry();
        }

        @Override public PlanLevels at(PlanLevels levels, BigDecimal price) {
            return levels.withEntry(price);
        }
    },
    STOP("Stopp", PriceLines.Kind.STOP) {
        @Override public BigDecimal of(PlanLevels levels) {
            return levels.stop();
        }

        @Override public PlanLevels at(PlanLevels levels, BigDecimal price) {
            return levels.withStop(price);
        }
    },
    TARGET("Ziel", PriceLines.Kind.TARGET) {
        @Override public BigDecimal of(PlanLevels levels) {
            return levels.target();
        }

        @Override public PlanLevels at(PlanLevels levels, BigDecimal price) {
            return levels.withTarget(price);
        }
    };

    private final String label;
    private final PriceLines.Kind kind;

    PlanPrice(String label, PriceLines.Kind kind) {
        this.label = label;
        this.kind = kind;
    }

    public String label() {
        return label;
    }

    PriceLines.Kind kind() {
        return kind;
    }

    public abstract BigDecimal of(PlanLevels levels);

    /**
     * The same levels with this price somewhere else.
     *
     * @throws IllegalArgumentException with a German sentence when it makes no sense there
     */
    public abstract PlanLevels at(PlanLevels levels, BigDecimal price);
}
