package com.aresstack.aitrader.domain.insight;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * An investment hypothesis: which development changes the conditions for which countries, sectors and companies,
 * what is expected of it, and what would refute it. It is the starting point of an analysis, not a buy signal.
 * A hypothesis is never edited in place; a change is a new version.
 *
 * @param id          stable id, e.g. {@code h-3}
 * @param version     1 for the first wording; 0 for a draft the store has not numbered yet
 * @param statement   the development and its expected effect, in the user's words
 * @param direction   what the hypothesis expects of the named instruments
 * @param countries   ISO 3166 alpha-2 codes of the countries it is about
 * @param sectors     sectors or industries it is about, as free text
 * @param instruments the securities it is to be checked against
 * @param horizon     the time frame, as free text, e.g. {@code 6 bis 12 Monate}
 * @param refutation  observations that would refute it
 * @param origin      who worded it
 */
public record Hypothesis(String id, int version, String title, String statement, Direction direction,
                         List<String> countries, List<String> sectors, List<Security> instruments, String horizon,
                         List<String> refutation, State state, Origin origin, Instant changedAt) {
    public enum Direction {
        RISING("steigende Kurse"), FALLING("fallende Kurse"), OPEN("offen");

        private final String label;

        Direction(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum State {
        OPEN("offen"), CONFIRMED("bestätigt"), REFUTED("widerlegt"), CLOSED("abgeschlossen");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** A manual judgement and a machine suggestion stay distinguishable for good. */
    public enum Origin { MANUAL, MACHINE_SUGGESTED }

    /**
     * A security named by a hypothesis.
     *
     * @param isin         the security; may be empty when only the broker's id is known
     * @param instrumentId the broker's instrument id; may be empty
     */
    public record Security(String isin, String instrumentId, String name) {
        public Security {
            isin = isin == null ? "" : isin.strip().toUpperCase(java.util.Locale.ROOT);
            instrumentId = instrumentId == null ? "" : instrumentId.strip();
            name = name == null || name.isBlank() ? (isin.isEmpty() ? instrumentId : isin) : name.strip();
            if (isin.isEmpty() && instrumentId.isEmpty()) throw new IllegalArgumentException("Wertpapier ohne Kennung.");
        }

        /** The key reports use for this security. */
        public String subject() {
            return isin.isEmpty() ? "instrument:" + instrumentId : "isin:" + isin;
        }
    }

    public Hypothesis {
        id = id == null ? "" : id.strip();
        if (version < 0) throw new IllegalArgumentException("Ungültige Version " + version);
        title = title == null ? "" : title.strip();
        statement = statement == null ? "" : statement.strip();
        if (title.isEmpty()) throw new IllegalArgumentException("Eine Hypothese braucht einen Titel.");
        direction = direction == null ? Direction.OPEN : direction;
        countries = countries == null ? List.of() : countries.stream().map(code -> code.strip().toUpperCase(java.util.Locale.ROOT))
                .filter(code -> !code.isEmpty()).distinct().toList();
        sectors = sectors == null ? List.of() : sectors.stream().map(String::strip).filter(text -> !text.isEmpty()).distinct().toList();
        instruments = instruments == null ? List.of() : List.copyOf(instruments);
        horizon = horizon == null ? "" : horizon.strip();
        refutation = refutation == null ? List.of() : refutation.stream().map(String::strip).filter(text -> !text.isEmpty()).toList();
        state = state == null ? State.OPEN : state;
        origin = origin == null ? Origin.MANUAL : origin;
        Objects.requireNonNull(changedAt, "changedAt");
    }

    public Hypothesis numbered(String newId, int number) {
        return new Hypothesis(newId, number, title, statement, direction, countries, sectors, instruments, horizon,
                refutation, state, origin, changedAt);
    }

    /** The same hypothesis with another state, as the draft of a new version. */
    public Hypothesis in(State next, Instant now) {
        return new Hypothesis(id, 0, title, statement, direction, countries, sectors, instruments, horizon, refutation, next, origin, now);
    }

    public String subject() {
        return "hypothesis:" + id;
    }
}
