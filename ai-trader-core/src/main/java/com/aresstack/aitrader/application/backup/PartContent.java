package com.aresstack.aitrader.application.backup;

import java.time.Instant;
import java.util.Objects;

/**
 * What there is of one kind of data, now or in a kept state.
 *
 * @param files       number of files, for the log and for tests; the user is not told about files
 * @param bytes       their size before packing
 * @param changed     when the newest of them was last changed
 * @param summary     how much it is in the user's words, e.g. "3 Listen, 27 Werte"; empty when nobody can say
 * @param fingerprint equal for equal content, so that a preview can tell what would change
 */
public record PartContent(int files, long bytes, Instant changed, String summary, String fingerprint) {
    public PartContent {
        Objects.requireNonNull(changed, "changed");
        summary = summary == null ? "" : summary.strip();
        fingerprint = fingerprint == null ? "" : fingerprint;
    }

    public PartContent withSummary(String text) {
        return new PartContent(files, bytes, changed, text, fingerprint);
    }

    /** Whether bringing back the other content would change nothing. */
    public boolean sameAs(PartContent other) {
        return other != null && !fingerprint.isEmpty() && fingerprint.equals(other.fingerprint);
    }
}
