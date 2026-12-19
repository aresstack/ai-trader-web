package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.util.Optional;

/**
 * Turns an index member, known only by ISIN and name, into a tradable watchlist entry with the
 * preferred listing. Implementations ask the broker; they may throw when it is unreachable.
 */
@FunctionalInterface
public interface IndexMemberResolver {
    /** The entry for the member, or empty when the broker does not know the instrument. */
    Optional<WatchlistEntry> resolve(IndexMember member);
}
