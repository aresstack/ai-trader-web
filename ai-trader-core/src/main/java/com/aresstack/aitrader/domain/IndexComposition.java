package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * An immutable snapshot of an index's members with an honest completeness status. Snapshots are
 * never merged or patched; a new collection produces a new snapshot and the history is kept.
 *
 * @param expectedCount member count the provider reported for the index, null when unknown
 * @param error         failure text when the status is {@link Status#ERROR}
 */
public record IndexComposition(String indexIsin, String indexName, Instant collectedAt, Status status,
                               Integer expectedCount, List<IndexMember> members, String source, String error) {
    /** Mirrors the collector's classification; removals may only be derived from COMPLETE snapshots. */
    public enum Status { COMPLETE, PARTIAL, UNAVAILABLE, ERROR }

    /** From this share of the counted members on a list stands for its index. */
    private static final double NEARLY_ALL = 0.9;

    public IndexComposition {
        Objects.requireNonNull(indexIsin, "indexIsin");
        indexName = indexName == null ? indexIsin : indexName;
        Objects.requireNonNull(collectedAt, "collectedAt");
        status = status == null ? Status.UNAVAILABLE : status;
        members = members == null ? List.of() : List.copyOf(members);
        source = source == null ? "" : source;
        // The provider's count is often older than its list: more members than it says are no gap.
        if (status == Status.PARTIAL && expectedCount != null && !members.isEmpty() && members.size() >= expectedCount) status = Status.COMPLETE;
    }

    public boolean complete() {
        return status == Status.COMPLETE;
    }

    /**
     * Whether only a part of the index is known, e.g. 4 of 575 members. A few members less than counted are no part: the
     * provider counts shares it has no page for.
     */
    public boolean fragment() {
        return expectedCount != null && members.size() < expectedCount * NEARLY_ALL;
    }

    public Optional<IndexMember> member(String isin) {
        return members.stream().filter(member -> member.isin().equalsIgnoreCase(isin)).findFirst();
    }

    /**
     * Members added and removed between two COMPLETE snapshots of the same index.
     *
     * @param added   members only in {@code to}
     * @param removed members only in {@code from}
     */
    public record Change(String indexIsin, Instant from, Instant to, List<IndexMember> added, List<IndexMember> removed,
                         int unchanged) {
        public boolean empty() {
            return added.isEmpty() && removed.isEmpty();
        }
    }
}
