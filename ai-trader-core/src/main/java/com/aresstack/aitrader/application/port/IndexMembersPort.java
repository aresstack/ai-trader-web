package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.MarketIndex;

/** Reads the members of one index from the provider; the result states how complete it is. */
public interface IndexMembersPort {
    IndexComposition collectMembers(MarketIndex index);

    /** Diff two COMPLETE snapshots of the same index; implementations reject incomplete input. */
    IndexComposition.Change compare(IndexComposition from, IndexComposition to);
}
