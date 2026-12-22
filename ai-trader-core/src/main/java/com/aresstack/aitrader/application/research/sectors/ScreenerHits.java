package com.aresstack.aitrader.application.research.sectors;

import java.util.Set;

/**
 * The symbols a screener profile currently selects, so sector comparison and market map can mark
 * them. The hits only mark; breadth and medians are always computed from all members of a group.
 */
public interface ScreenerHits {
    /** Name of the profile the hits come from, empty when none is active. */
    String profile();

    /** Upper-case symbols; empty when no screener result is available. */
    Set<String> symbols();

    static ScreenerHits none() {
        return of("", Set.of());
    }

    static ScreenerHits of(String profile, Set<String> symbols) {
        Set<String> upper = symbols.stream().map(symbol -> symbol.toUpperCase(java.util.Locale.ROOT))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        return new ScreenerHits() {
            @Override public String profile() {
                return profile == null ? "" : profile;
            }

            @Override public Set<String> symbols() {
                return upper;
            }
        };
    }

    default boolean contains(String symbol) {
        return symbol != null && symbols().contains(symbol.toUpperCase(java.util.Locale.ROOT));
    }
}
