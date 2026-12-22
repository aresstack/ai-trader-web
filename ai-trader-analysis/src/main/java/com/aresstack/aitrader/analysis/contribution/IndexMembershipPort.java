package com.aresstack.aitrader.analysis.contribution;

import java.time.Instant;
import java.util.List;

/** The composition of an index over time. Blocking; call from a worker thread. */
public interface IndexMembershipPort {
    /**
     * @param group     sector or industry, empty when unknown
     * @param validFrom member from this instant on; null when it was a member as far back as known
     * @param validTo   left the index at this instant; null while it is a member
     */
    record Membership(String isin, String name, String group, Instant validFrom, Instant validTo) {
        public Membership {
            group = group == null ? "" : group;
        }
    }

    /** Current and former members with the period they belong to the index; empty when the index is unknown. */
    List<Membership> members(String indexIsin);
}
