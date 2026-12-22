package com.aresstack.aitrader.domain.research.etf;

import java.util.List;

/**
 * How a share class relates to a profile, with the reasons in the user's language.
 */
public record EtfMatch(Grade grade, List<String> reasons) {
    public enum Grade {
        /** The wanted index and every demanded criterion are stated and fit. */
        DIRECT("Direkter Treffer"),
        /** The wanted index, but at least one demanded criterion is not stated by any source. */
        UNVERIFIED("Ungeprüft"),
        /** A different index or a share class the profile does not ask for; shown apart, never swapped in. */
        ALTERNATIVE("Abweichende Alternative");

        private final String label;

        Grade(String label) { this.label = label; }

        public String label() { return label; }
    }

    public EtfMatch {
        java.util.Objects.requireNonNull(grade, "grade");
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
    }

    public boolean direct() {
        return grade == Grade.DIRECT;
    }

    public String explanation() {
        return String.join("; ", reasons);
    }
}
