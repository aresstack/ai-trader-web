package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternQuality;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

/**
 * One bullish pattern of the catalogue. A formation counts from the close that confirms it, a candle pattern from its
 * last candle. The pattern alone carries no idea: only one whose earlier cases did better than buying on any day does.
 */
final class PatternRule implements ChartRule {
    private static final PatternRegistry REGISTRY = PatternRegistry.standard();
    private static final Set<PatternKind> KINDS = EnumSet.noneOf(PatternKind.class);

    static {
        for (PatternKind kind : PatternKind.values()) {
            boolean rises = kind.direction() == PatternDirection.BULLISH || kind == PatternKind.TRIANGLE || kind == PatternKind.RECTANGLE;
            if (rises && !kind.frequent() && kind.category() != PatternCategory.TREND) KINDS.add(kind);
        }
    }

    /** The matches of all wanted kinds in one course; the detection runs once for all rules. */
    private record Matches(Map<PatternKind, List<PatternMatch>> byKind) {
        static Matches of(Course course) {
            Map<PatternKind, List<PatternMatch>> sorted = new EnumMap<>(PatternKind.class);
            PatternSeries series = PatternSeries.of(course.open, course.high, course.low, course.close);
            for (PatternMatch match : REGISTRY.detect(series, KINDS)) {
                if (match.confirmed() && match.direction() == PatternDirection.BULLISH) sorted.computeIfAbsent(match.kind(), kind -> new ArrayList<>()).add(match);
            }
            return new Matches(sorted);
        }
    }

    private final PatternKind kind;

    private PatternRule(PatternKind kind) {
        this.kind = kind;
    }

    static List<ChartRule> all() {
        return KINDS.stream().map(kind -> (ChartRule) new PatternRule(kind)).toList();
    }

    @Override public String id() {
        return "pattern/" + kind.id();
    }

    @Override public String name() {
        return kind.label();
    }

    @Override public boolean standsAlone() {
        return false;
    }

    @Override public boolean supportsUnproven() {
        return formation();
    }

    private boolean formation() {
        return kind.category() == PatternCategory.CHART;
    }

    @Override public List<Signal> signals(Course course) {
        List<Signal> found = new ArrayList<>();
        for (PatternMatch match : course.share(Matches.class, Matches::of).byKind().getOrDefault(kind, List.of())) {
            Signal signal = formation() ? formation(course, match) : candles(course, match);
            if (signal == null || !found.isEmpty() && found.getLast().index() >= signal.index()) continue;
            found.add(signal);
        }
        return found;
    }

    /** Back below the line that confirmed it, the formation has failed; its height is the way to go. */
    private static Signal formation(Course course, PatternMatch match) {
        int i = match.resolvedIndex();
        double range = course.atr[i], price = course.close[i];
        if (!(range > 0)) return null;
        double line = match.lines().stream().filter(one -> one.role() == PatternMatch.LineRole.TRIGGER).mapToDouble(one -> one.at(i)).findFirst().orElse(price);
        if (line > price || line < price - 3 * range) line = price;
        double top = Double.NEGATIVE_INFINITY, bottom = Double.POSITIVE_INFINITY;
        for (PatternMatch.Point point : match.points()) {
            top = Math.max(top, point.price());
            bottom = Math.min(bottom, point.price());
        }
        double stop = line - 1.5 * range, target = line + (top - bottom);
        return stop <= 0 || target <= price ? null : new Signal(i, stop, target, Horizon.WEEKS, match.startIndex(), match);
    }

    private static Signal candles(Course course, PatternMatch match) {
        int i = match.knownIndex();
        if (!(course.atr[i] > 0)) return null;
        double price = course.close[i];
        double distance = Math.max(course.atr[i], price - (course.low[course.lowest(match.startIndex(), i)] - 0.25 * course.atr[i]));
        double stop = price - distance;
        int goal = ChartPlanner.goal(course, i, true, distance);
        double target = goal < 0 ? ChartPlanner.free(price, true, distance) : course.high[goal];
        return stop <= 0 ? null : new Signal(i, stop, target, Horizon.DAYS, match.startIndex(), match);
    }

    @Override public void explain(Course course, Signal signal, IdeaSecurity security, Candidate.Builder idea, LocalDate today) {
        PatternMatch match = (PatternMatch) signal.detail();
        int i = signal.index();
        String day = IdeaText.day(course.day(i), today);
        OptionalInt quality = PatternQuality.score(match);
        String text = formation() ? kind.label() + " bestätigt: Die Aktie schloss am " + day + " über der entscheidenden Linie."
                : "Kerzenmuster „" + kind.label() + "“ vom " + day + ", nach Lehrbuch ein Zeichen für steigende Kurse.";
        String basis = "Mustererkennung auf Tageskursen seit " + IdeaText.day(course.day(match.startIndex()), today)
                + (quality.isPresent() ? ", " + quality.getAsInt() + " % Übereinstimmung mit der Musterform" : "");
        idea.because(new IdeaReason("pattern", ReasonOrigin.CHART, text, basis, formation() ? 20 : 14));
        idea.lapses("Schließt die Aktie unter " + IdeaText.price(signal.stop(), security.currency()) + ", ist das Muster gescheitert.");
    }
}
