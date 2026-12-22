package com.aresstack.aitrader.domain.insider;

import java.time.Instant;
import java.util.List;

/**
 * A report line with its history of corrections.
 *
 * @param current      the line as valid at the time of the view
 * @param earlier      versions it replaced, oldest first; empty for an uncorrected line
 * @param correctedAt  when the correction of {@code current} became public; null when it is the original
 * @param originalMissing a correction whose original report is not in the delivered data
 */
public record InsiderRecord(InsiderTransaction current, List<InsiderTransaction> earlier, Instant correctedAt,
                            boolean originalMissing) {
    public InsiderRecord {
        earlier = earlier == null ? List.of() : List.copyOf(earlier);
    }

    public int version() {
        return earlier.size() + 1;
    }
}
