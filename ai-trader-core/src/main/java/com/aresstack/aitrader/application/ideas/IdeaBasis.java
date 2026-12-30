package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.TradeIdea;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * On how much the ideas were measured, to tell the first hours of the program from every later one: it begins with one year of prices of the first
 * shares and reads the rest in the background. What came up on a fraction of that has to prove itself again.
 *
 * @param cases of each source, as they were when an idea was last put to the test for it
 * @param early the ideas that were open when a source had at least twice as many cases as before, and that nothing has confirmed since
 */
public record IdeaBasis(Map<String, Long> cases, Set<String> early) {
    static final IdeaBasis NONE = new IdeaBasis(Map.of(), Set.of());
    /** A rule that is seldom met has twice as many cases after a handful of new ones; that says nothing. */
    private static final int WORTHWHILE = 100;

    public IdeaBasis {
        cases = cases == null ? Map.of() : Map.copyOf(cases);
        early = early == null ? Set.of() : Set.copyOf(early);
    }

    /**
     * @param now  the cases of each source by now
     * @param open the ideas that are followed at the moment; those of the advisors rest on their own word
     */
    IdeaBasis next(Map<String, Long> now, Collection<TradeIdea> open) {
        Map<String, Long> known = new TreeMap<>(cases);
        boolean far = false;
        for (Map.Entry<String, Long> source : now.entrySet()) {
            long then = cases.getOrDefault(source.getKey(), 0L), count = source.getValue();
            if (count == 0 || then > 0 && count < Math.max(2 * then, then + WORTHWHILE)) continue;
            known.put(source.getKey(), count);
            far |= then > 0;
        }
        Set<String> ids = open.stream().filter(idea -> !idea.byAdvisor()).map(TradeIdea::id).collect(Collectors.toSet());
        if (!far) ids.retainAll(early);
        return new IdeaBasis(known, ids);
    }

    IdeaBasis without(Collection<String> confirmed) {
        Set<String> left = new HashSet<>(early);
        left.removeAll(confirmed);
        return new IdeaBasis(cases, left);
    }
}
