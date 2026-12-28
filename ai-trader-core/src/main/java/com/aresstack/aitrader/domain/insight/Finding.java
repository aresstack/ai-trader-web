package com.aresstack.aitrader.domain.insight;

import java.util.Objects;

/**
 * One statement of a report. Its kind says what the statement rests on, so a reader never mistakes a model's
 * conclusion for an observed fact. Its signal says which way it points for the security it is about; whether
 * that supports or contradicts a hypothesis is decided where the hypothesis is weighed, not here, so one
 * partial report serves several hypotheses.
 *
 * @param text   the statement, in the user's language
 * @param source where it comes from, e.g. a data source, a publisher or a method id; empty when it is the
 *               report's own
 */
public record Finding(Kind kind, Signal signal, String text, String source) {
    public enum Kind {
        /** Observed and attributable to a source, e.g. a headline or a reported figure. */
        FACT("Fakt"),
        /** Computed from observed data by a fixed method. */
        METRIC("Kennzahl"),
        /** Assumed by the user, a provider or the method; not observed. */
        ASSUMPTION("Annahme"),
        /** Concluded by a language model. */
        AI_CONCLUSION("KI-Schluss"),
        /** Data that would be needed and is missing. */
        GAP("Datenlücke");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum Signal {
        UP("spricht für steigende Kurse"), DOWN("spricht für fallende Kurse"), NONE("ohne Richtung");

        private final String label;

        Signal(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public Finding {
        Objects.requireNonNull(kind, "kind");
        signal = signal == null ? Signal.NONE : signal;
        text = text == null ? "" : text.strip();
        source = source == null ? "" : source.strip();
        if (text.isEmpty()) throw new IllegalArgumentException("Ein Befund braucht einen Text.");
    }

    public static Finding fact(String text, String source) {
        return new Finding(Kind.FACT, Signal.NONE, text, source);
    }

    public static Finding metric(String text, String source) {
        return new Finding(Kind.METRIC, Signal.NONE, text, source);
    }

    public static Finding metric(String text, String source, Signal signal) {
        return new Finding(Kind.METRIC, signal, text, source);
    }

    public static Finding assumption(String text, String source) {
        return new Finding(Kind.ASSUMPTION, Signal.NONE, text, source);
    }

    public static Finding gap(String text) {
        return new Finding(Kind.GAP, Signal.NONE, text, "");
    }
}
