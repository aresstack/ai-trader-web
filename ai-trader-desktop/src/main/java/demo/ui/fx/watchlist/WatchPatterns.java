package demo.ui.fx.watchlist;

import com.aresstack.aitrader.analysis.evidence.PatternSubjects;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.watchlist.FiguresBook;
import com.aresstack.aitrader.application.watchlist.WatchFigures;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Chart patterns the last days completed, found with the same rules as in the chart. Only what is rare enough to be worth a
 * look counts: a formation whose line was broken, and the few candle patterns that mark a turn. The many small shapes that
 * every other chart shows stay in the chart.
 */
final class WatchPatterns implements FiguresBook.Spotter {
    /** A pattern older than this many trading days is no news. */
    private static final int FRESH_BARS = 3;
    private static final Set<PatternKind> TURNS = EnumSet.of(PatternKind.HAMMER, PatternKind.MORNING_STAR, PatternKind.MORNING_DOJI_STAR,
            PatternKind.EVENING_STAR, PatternKind.EVENING_DOJI_STAR);

    private final PatternRegistry registry = PatternRegistry.standard();
    private final Set<PatternKind> kinds = EnumSet.copyOf(TURNS);

    WatchPatterns() {
        for (PatternKind kind : PatternKind.of(PatternCategory.CHART)) if (kind.direction() != PatternDirection.NEUTRAL) kinds.add(kind);
    }

    @Override public List<WatchFigures.Pattern> spot(List<DailyBar> bars) {
        int size = bars.size();
        if (size < 30) return List.of();
        PatternSeries series = PatternSeries.of(prices(bars.stream().map(DailyBar::open).toList()), prices(bars.stream().map(DailyBar::high).toList()),
                prices(bars.stream().map(DailyBar::low).toList()), prices(bars.stream().map(DailyBar::close).toList()));
        record Found(int bar, boolean formation, WatchFigures.Pattern pattern) {
        }
        List<Found> found = new ArrayList<>();
        for (PatternMatch match : registry.detect(series, kinds)) {
            boolean formation = match.kind().category() == PatternCategory.CHART;
            if (formation && match.status() != PatternMatch.Status.CONFIRMED) continue;
            int bar = formation ? match.resolvedIndex() : match.knownIndex();
            if (bar < size - FRESH_BARS || bar >= size) continue;
            found.add(new Found(bar, formation, new WatchFigures.Pattern(match.kind().label(), meaning(match.direction()), bars.get(bar).session(),
                    PatternSubjects.of(match))));
        }
        // The last one is the one a list shows: the newest, and of one day the formation before the single candle.
        found.sort(Comparator.comparingInt(Found::bar).thenComparing(Found::formation));
        return found.stream().map(Found::pattern).toList();
    }

    private static double[] prices(Collection<? extends Number> values) {
        return values.stream().mapToDouble(Number::doubleValue).toArray();
    }

    private static String meaning(PatternDirection direction) {
        return "Nach dem Lehrbuch " + (direction == PatternDirection.BULLISH ? "steigt" : "fällt") + " der Kurs danach eher; sicher ist das nicht.";
    }
}
