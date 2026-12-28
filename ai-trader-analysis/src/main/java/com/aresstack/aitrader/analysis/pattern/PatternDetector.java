package com.aresstack.aitrader.analysis.pattern;

import java.util.List;
import java.util.Set;

/**
 * One source of pattern matches: our own rules, or an adapter around a library. A detector must
 * be causal: a match with {@code knownIndex} k may depend on candles 0..k only, so running it on
 * the first k+1 candles finds the same match.
 */
public interface PatternDetector {
    /** The kinds this detector can find. */
    Set<PatternKind> kinds();

    /** Matches of the wanted kinds, in any order. */
    List<PatternMatch> detect(PatternSeries series, Set<PatternKind> wanted, PatternSettings settings);
}
