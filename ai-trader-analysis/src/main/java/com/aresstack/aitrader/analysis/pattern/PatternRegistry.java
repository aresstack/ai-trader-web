package com.aresstack.aitrader.analysis.pattern;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The detectors behind the pattern catalogue. Chart, screener, backtest, assistant and MCP all
 * ask here, so they get the same matches. The recognition only describes; it never trades.
 */
public final class PatternRegistry {
    private final List<PatternDetector> detectors = new ArrayList<>();

    /** Our own rules for the whole catalogue of issue 32. */
    public static PatternRegistry standard() {
        return new PatternRegistry().register(new CandlePatterns()).register(new ChartFormations()).register(new TrendChannels());
    }

    /** Add a detector; for a kind several detectors know, the one registered first answers. */
    public PatternRegistry register(PatternDetector detector) {
        detectors.add(detector);
        return this;
    }

    /** Kinds at least one detector can find. */
    public Set<PatternKind> supported() {
        Set<PatternKind> kinds = EnumSet.noneOf(PatternKind.class);
        for (PatternDetector detector : detectors) kinds.addAll(detector.kinds());
        return kinds;
    }

    /** Matches of the wanted kinds by the tolerances the application uses ({@link PatternRules}). */
    public List<PatternMatch> detect(PatternSeries series, Set<PatternKind> wanted) {
        return detect(series, wanted, PatternRules.inForce());
    }

    /** Matches of the wanted kinds, ordered by the candle that made them known, then by start. */
    public List<PatternMatch> detect(PatternSeries series, Set<PatternKind> wanted, PatternSettings settings) {
        List<PatternMatch> matches = new ArrayList<>();
        if (series.size() == 0 || wanted.isEmpty()) return matches;
        Set<PatternKind> open = EnumSet.noneOf(PatternKind.class);
        open.addAll(wanted);
        for (PatternDetector detector : detectors) {
            Set<PatternKind> mine = EnumSet.noneOf(PatternKind.class);
            for (PatternKind kind : detector.kinds()) {
                if (open.contains(kind)) mine.add(kind);
            }
            if (mine.isEmpty()) continue;
            open.removeAll(mine);
            matches.addAll(detector.detect(series, mine, settings));
        }
        matches.sort(Comparator.comparingInt(PatternMatch::knownIndex).thenComparingInt(PatternMatch::startIndex)
                .thenComparing(PatternMatch::kind));
        return matches;
    }
}
