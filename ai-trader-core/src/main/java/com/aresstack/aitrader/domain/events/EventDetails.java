package com.aresstack.aitrader.domain.events;

import java.math.BigDecimal;
import java.util.Optional;

/** Figures that belong to one kind of event. Every figure is null when the source does not document it. */
public sealed interface EventDetails {
    /** No figures. */
    record None() implements EventDetails { }

    EventDetails NONE = new None();

    /**
     * Estimates and results of a report.
     *
     * @param epsEstimate     expected earnings per share
     * @param epsActual       reported earnings per share; null before the report
     * @param revenueEstimate expected revenue in {@code currency}
     * @param revenueActual   reported revenue in {@code currency}
     * @param reaction        move of the price on the first trading day that could answer the report, in percent
     */
    record Earnings(BigDecimal epsEstimate, BigDecimal epsActual, BigDecimal revenueEstimate, BigDecimal revenueActual,
                    String currency, BigDecimal reaction) implements EventDetails {
        public Earnings {
            currency = currency == null ? "" : currency.strip();
        }

        /** Most sources know nothing of the price. */
        public Earnings(BigDecimal epsEstimate, BigDecimal epsActual, BigDecimal revenueEstimate, BigDecimal revenueActual, String currency) {
            this(epsEstimate, epsActual, revenueEstimate, revenueActual, currency, null);
        }

        /** Reported minus expected earnings per share; empty until both are documented. */
        public Optional<BigDecimal> epsSurprise() {
            return epsEstimate == null || epsActual == null ? Optional.empty() : Optional.of(epsActual.subtract(epsEstimate));
        }

        /** Whether the company has published its results; before that there are expectations only. */
        public boolean published() {
            return epsActual != null || revenueActual != null;
        }
    }

    /**
     * A dividend. Ex day and payment day are two events; each carries the amount.
     *
     * @param amount   dividend per share; null when the source shows none
     * @param currency currency of the amount
     */
    record Dividend(BigDecimal amount, String currency) implements EventDetails {
        public Dividend {
            currency = currency == null ? "" : currency.strip();
        }
    }

    /**
     * One value of an economic figure with what it measures.
     *
     * @param unit   unit as the source shows it, e.g. "%", "Tsd."
     * @param period reporting period as the source shows it, e.g. "Nov"
     */
    record Reading(BigDecimal value, String unit, String period) {
        public Reading {
            java.util.Objects.requireNonNull(value, "value");
            unit = unit == null ? "" : unit.strip();
            period = period == null ? "" : period.strip();
        }

        public boolean comparableWith(Reading other) {
            return other != null && unit.equalsIgnoreCase(other.unit) && period.equalsIgnoreCase(other.period);
        }
    }

    /**
     * An economic figure.
     *
     * @param title     name of the figure, e.g. "Nonfarm Payrolls"
     * @param previous  value of the period before; null when not documented
     * @param consensus expected value; null when not documented
     * @param actual    published value; null before the publication or when not documented
     */
    record Economic(String title, Reading previous, Reading consensus, Reading actual) implements EventDetails {
        public Economic {
            title = title == null ? "" : title.strip();
        }

        /**
         * Published minus expected value. Only after the publication and only when both values share
         * unit and period; anything else stays empty instead of comparing unlike figures.
         */
        public Optional<BigDecimal> surprise() {
            if (actual == null || consensus == null || !actual.comparableWith(consensus)) return Optional.empty();
            return Optional.of(actual.value().subtract(consensus.value()));
        }

        /** Why no deviation is shown; empty when {@link #surprise()} has a value. */
        public String surpriseHint() {
            if (actual == null) return "noch nicht veröffentlicht";
            if (consensus == null) return "kein Konsens belegt";
            if (!actual.comparableWith(consensus)) return "Einheit oder Periode nicht vergleichbar";
            return "";
        }
    }
}
