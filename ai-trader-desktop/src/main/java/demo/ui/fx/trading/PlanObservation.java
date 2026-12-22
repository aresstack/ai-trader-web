package demo.ui.fx.trading;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Something the user took into account when planning: a message, an insider report, the distance
 * to the sector, a date. It is written down once, with its source, how old the data was and the
 * date as it was known then, and it is never rewritten. What is learned later is appended as a
 * change with its own time, so the original decision stays readable as it was made.
 *
 * @param planVersion the plan version in force when the observation was recorded
 * @param key         identity of the observed thing at its source, e.g. a calendar event id; empty for a manual entry
 * @param dataAsOf    how current the source's data was; {@code null} when the source did not say
 * @param knownDate   the date as it was known then, in words (e.g. "12.03.2026 nach Börsenschluss, geschätzt"); empty for none
 * @param state       the observed state in a comparable form, to recognise a later difference
 * @param changes     what differed later, oldest first
 */
public record PlanObservation(String id, String planId, int planVersion, Kind kind, String key, String text, String source,
                              Instant dataAsOf, String knownDate, String state, Instant recordedAt, List<Change> changes) {
    public enum Kind {
        NEWS("Nachricht"), INSIDER("Insidermeldung"), SECTOR("Branchenabstand"), EVENT("Termin"), NOTE("Notiz");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * A difference noticed after the observation was recorded.
     *
     * @param state the newly observed state; a further change is only noted when it differs from this one
     */
    public record Change(Instant notedAt, String text, String state) {
        public Change {
            Objects.requireNonNull(notedAt, "notedAt");
            text = text == null ? "" : text;
            state = state == null ? "" : state;
        }
    }

    public PlanObservation {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(planId, "planId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(recordedAt, "recordedAt");
        key = key == null ? "" : key;
        text = text == null ? "" : text.strip();
        source = source == null ? "" : source.strip();
        knownDate = knownDate == null ? "" : knownDate.strip();
        state = state == null ? "" : state;
        changes = changes == null ? List.of() : List.copyOf(changes);
    }

    /** The state last seen: the newest change, or the original when nothing changed. */
    public String latestState() {
        return changes.isEmpty() ? state : changes.get(changes.size() - 1).state();
    }

    public boolean changed() {
        return !changes.isEmpty();
    }

    /**
     * What is on offer right now at a source, before the user records it.
     *
     * @param state see {@link PlanObservation#state()}
     */
    public record Candidate(Kind kind, String key, String text, String source, Instant dataAsOf, String knownDate, String state) {
    }
}
