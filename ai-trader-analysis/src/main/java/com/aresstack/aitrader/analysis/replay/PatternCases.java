package com.aresstack.aitrader.analysis.replay;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternQuality;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.application.replay.CaseFinder;
import com.aresstack.aitrader.domain.replay.CourseFigures;
import com.aresstack.aitrader.domain.replay.ReplayCase;
import com.aresstack.aitrader.domain.replay.ReplayChoice;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayWords;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * Asks which formation the marked stretch of a course shows. Only clean shapes are asked about,
 * found by the same rules as in the chart and as they could be found on that day. The two wrong
 * names are ones the rules do not see there and nobody could mix up with the right one; "none of
 * them" is always among the answers and right about once in six cases.
 */
public final class PatternCases implements CaseFinder {
    /** Id of the answer that names no formation. */
    public static final String NONE = "keines";

    /** What is asked about: the formations people learn first. */
    private static final Set<PatternKind> ASKED = Collections.unmodifiableSet(EnumSet.of(PatternKind.DOUBLE_BOTTOM, PatternKind.DOUBLE_TOP,
            PatternKind.HEAD_AND_SHOULDERS, PatternKind.INVERTED_HEAD_AND_SHOULDERS, PatternKind.TRIANGLE, PatternKind.RECTANGLE,
            PatternKind.BULLISH_FLAG, PatternKind.BEARISH_FLAG, PatternKind.CUP_AND_HANDLE, PatternKind.RISING_WEDGE, PatternKind.FALLING_WEDGE));
    private static final Set<PatternKind> FORMATIONS = Collections.unmodifiableSet(formations());
    /** Shapes that look alike or contain each other; two of a group are never offered together. */
    private static final List<Set<PatternKind>> ALIKE = List.of(
            EnumSet.of(PatternKind.TRIANGLE, PatternKind.RISING_WEDGE, PatternKind.FALLING_WEDGE, PatternKind.BULLISH_PENNANT, PatternKind.BEARISH_PENNANT),
            EnumSet.of(PatternKind.RECTANGLE, PatternKind.DOUBLE_TOP, PatternKind.DOUBLE_BOTTOM, PatternKind.TRIPLE_TOP, PatternKind.TRIPLE_BOTTOM),
            EnumSet.of(PatternKind.BULLISH_FLAG, PatternKind.BULLISH_PENNANT, PatternKind.RISING_WEDGE, PatternKind.RECTANGLE),
            EnumSet.of(PatternKind.BEARISH_FLAG, PatternKind.BEARISH_PENNANT, PatternKind.FALLING_WEDGE, PatternKind.RECTANGLE),
            EnumSet.of(PatternKind.CUP_AND_HANDLE, PatternKind.DOUBLE_BOTTOM, PatternKind.INVERTED_HEAD_AND_SHOULDERS));

    /** A second formation of this quality disputes the answer; one of the lower is at least not offered as a wrong one. */
    private static final int DISPUTES = 64, VISIBLE = 40;
    private static final int NARROWEST = 14, WIDEST = 90;
    /** So many formations of a kind are looked at more closely in each course. */
    private static final int PER_KIND = 2;

    private final PatternRegistry registry = PatternRegistry.standard();

    private static Set<PatternKind> formations() {
        Set<PatternKind> kinds = EnumSet.noneOf(PatternKind.class);
        for (PatternKind kind : PatternKind.values()) if (kind.category() == PatternCategory.CHART) kinds.add(kind);
        // An impulse of five waves can be read into nearly every trend; it disputes no other shape.
        kinds.remove(PatternKind.ELLIOTT_WAVE);
        return kinds;
    }

    @Override public ReplayExercise exercise() {
        return ReplayExercise.PATTERN;
    }

    @Override public List<ReplayCase> find(ReplayCourse course, RandomGenerator random) {
        CourseFigures figures = CourseFigures.of(course.bars());
        List<PatternMatch> found = new ArrayList<>(registry.detect(series(figures, 0, figures.size()), ASKED).stream()
                .filter(match -> clean(match) && match.endIndex() - match.startIndex() <= WIDEST).toList());
        Collections.shuffle(found, new Random(random.nextLong()));
        List<ReplayCase> cases = new ArrayList<>();
        Map<PatternKind, Integer> perKind = new EnumMap<>(PatternKind.class);
        int looked = 0;
        for (PatternMatch match : found) {
            // Triangles are everywhere; the rarer shapes get their chance too.
            if (perKind.getOrDefault(match.kind(), 0) >= PER_KIND) continue;
            int moment = match.knownIndex() + random.nextInt(3);
            if (!CaseFinder.sound(exercise(), course, figures, moment)) continue;
            looked++;
            perKind.merge(match.kind(), 1, Integer::sum);
            asked(course, figures, moment, match.kind(), random).ifPresent(cases::add);
        }
        // Without a formation there are far more days; one for every five with one keeps the answer honest.
        for (int i = 0; i < looked; i++) {
            if (random.nextInt(5) != 0) continue;
            int moment = ReplayCase.SHORTEST_HISTORY + random.nextInt(Math.max(1, course.size() - ReplayCase.SHORTEST_HISTORY));
            if (CaseFinder.sound(exercise(), course, figures, moment)) none(course, figures, moment, random).ifPresent(cases::add);
        }
        return cases;
    }

    /**
     * The formation a case asked about, for drawing it once the case is over. The prices are those
     * of the case up to the day asked about.
     *
     * @param answer id of the right answer
     */
    public Optional<PatternMatch> shown(double[] open, double[] high, double[] low, double[] close, String answer) {
        // All formations at once, as in the search: what a detector reports of one kind depends on the others.
        return PatternKind.byId(answer).flatMap(kind -> latest(registry.detect(PatternSeries.of(open, high, low, close), FORMATIONS), kind));
    }

    private static Optional<PatternMatch> latest(List<PatternMatch> matches, PatternKind kind) {
        return matches.stream().filter(match -> match.kind() == kind && clean(match)).max(Comparator.comparingInt(PatternMatch::knownIndex));
    }

    private Optional<ReplayCase> asked(ReplayCourse course, CourseFigures figures, int moment, PatternKind kind, RandomGenerator random) {
        int from = Math.max(0, moment - ReplayCase.HISTORY);
        // Judged by what the user sees: a shape needs its surroundings, and the case begins later than the course.
        List<PatternMatch> seen = registry.detect(series(figures, from, moment + 1), FORMATIONS);
        Optional<PatternMatch> found = latest(seen, kind);
        if (found.isEmpty() || moment - from - found.get().knownIndex() > 3) return Optional.empty();
        PatternMatch match = found.get();
        if (match.statusAt(moment - from).orElse(PatternMatch.Status.EXPIRED) == PatternMatch.Status.FAILED) return Optional.empty();
        int span = moment - from - match.startIndex() + 1;
        if (span < NARROWEST) return Optional.empty();
        int since = moment - from - span + 1;
        // A second formation just as clear would make two answers right.
        if (visible(seen, since, DISPUTES).stream().anyMatch(other -> other != kind && ASKED.contains(other))) return Optional.empty();
        List<ReplayChoice> choices = choices(kind, visible(seen, since, VISIBLE), random);
        if (choices.size() < 4) return Optional.empty();
        int expected = match.direction() == PatternDirection.BULLISH ? 1 : match.direction() == PatternDirection.BEARISH ? -1 : 0;
        return Optional.of(ReplayCase.question(exercise(), course, moment, span, choices, kind.id(), hint(match, 100 / figures.close(moment)), expected));
    }

    private Optional<ReplayCase> none(ReplayCourse course, CourseFigures figures, int moment, RandomGenerator random) {
        int from = Math.max(0, moment - ReplayCase.HISTORY), span = 30 + random.nextInt(35);
        List<PatternMatch> seen = registry.detect(series(figures, from, moment + 1), FORMATIONS);
        if (!visible(seen, moment - from - span + 1, 20).isEmpty()) return Optional.empty();
        List<ReplayChoice> choices = choices(null, Set.of(), random);
        return Optional.of(ReplayCase.question(exercise(), course, moment, span, choices, NONE,
                "Keines davon: In diesem Abschnitt passen Hochs und Tiefs zu keinem der bekannten Muster.", 0));
    }

    /** The formations that lie mostly within the stretch from {@code since} on. */
    private static Set<PatternKind> visible(List<PatternMatch> matches, int since, int quality) {
        Set<PatternKind> kinds = EnumSet.noneOf(PatternKind.class);
        for (PatternMatch match : matches) {
            boolean within = match.endIndex() - Math.max(since, match.startIndex()) >= (match.endIndex() - match.startIndex()) / 2;
            if (within && PatternQuality.score(match).orElse(0) >= quality) kinds.add(match.kind());
        }
        return kinds;
    }

    /** The right name, two wrong ones and "none"; three wrong ones where none is right. */
    private static List<ReplayChoice> choices(PatternKind right, Set<PatternKind> there, RandomGenerator random) {
        List<PatternKind> others = new ArrayList<>(ASKED);
        others.removeAll(there);
        Collections.shuffle(others, new Random(random.nextLong()));
        List<PatternKind> offered = new ArrayList<>();
        if (right != null) offered.add(right);
        for (PatternKind other : others) {
            if (offered.size() == 3) break;
            if (offered.stream().noneMatch(kind -> alike(kind, other))) offered.add(other);
        }
        if (offered.size() < 3) return List.of();
        offered.sort(Comparator.naturalOrder());
        List<ReplayChoice> choices = new ArrayList<>(offered.stream().map(kind -> new ReplayChoice(kind.id(), kind.label())).toList());
        choices.add(new ReplayChoice(NONE, "Keines davon"));
        return choices;
    }

    private static boolean alike(PatternKind a, PatternKind b) {
        return a == b || ALIKE.stream().anyMatch(group -> group.contains(a) && group.contains(b));
    }

    /** Flags and cups reach high values far less often than shapes between two borders. */
    private static boolean clean(PatternMatch match) {
        int least = switch (match.kind()) {
            case BULLISH_FLAG, BEARISH_FLAG, CUP_AND_HANDLE -> 62;
            default -> 74;
        };
        return PatternQuality.score(match).orElse(0) >= least;
    }

    private static PatternSeries series(CourseFigures figures, int from, int to) {
        double[][] prices = new double[4][to - from];
        Arrays.setAll(prices[0], i -> figures.open(from + i));
        Arrays.setAll(prices[1], i -> figures.high(from + i));
        Arrays.setAll(prices[2], i -> figures.low(from + i));
        Arrays.setAll(prices[3], i -> figures.close(from + i));
        return PatternSeries.of(prices[0], prices[1], prices[2], prices[3]);
    }

    private static String hint(PatternMatch match, double factor) {
        List<PatternMatch.Point> points = match.points();
        String name = match.kind().label() + ": ";
        return name + switch (match.kind()) {
            case DOUBLE_BOTTOM -> "Zweimal drehte der Kurs auf fast gleicher Höhe nach oben, bei " + price(points, 0, factor) + " und " + price(points, 2, factor) + ".";
            case DOUBLE_TOP -> "Zweimal kam der Kurs auf fast gleicher Höhe nicht weiter, bei " + price(points, 0, factor) + " und " + price(points, 2, factor) + ".";
            case HEAD_AND_SHOULDERS -> "Das Hoch in der Mitte bei " + price(points, 2, factor) + " überragt die beiden daneben, und das letzte ist schon wieder niedriger.";
            case INVERTED_HEAD_AND_SHOULDERS -> "Das Tief in der Mitte bei " + price(points, 2, factor) + " liegt unter den beiden daneben, und das letzte ist schon wieder höher.";
            case TRIANGLE -> "Hochs und Tiefs laufen aufeinander zu, die Ausschläge werden immer kleiner.";
            case RECTANGLE -> "Der Kurs prallt oben und unten immer wieder an denselben Grenzen ab.";
            case BULLISH_FLAG -> "Nach einem steilen Anstieg gibt der Kurs in einem schmalen Kanal nur wenig davon ab.";
            case BEARISH_FLAG -> "Nach einem steilen Fall holt der Kurs in einem schmalen Kanal nur wenig davon auf.";
            case CUP_AND_HANDLE -> "Ein runder Boden führt zum alten Hoch zurück, danach folgt nur ein kleiner Rücksetzer.";
            case RISING_WEDGE -> "Hochs und Tiefs steigen, kommen sich dabei aber immer näher.";
            case FALLING_WEDGE -> "Hochs und Tiefs fallen, kommen sich dabei aber immer näher.";
            default -> "Die Hochs und Tiefs im markierten Abschnitt bilden diese Form.";
        };
    }

    private static String price(List<PatternMatch.Point> points, int index, double factor) {
        return ReplayWords.price(points.get(index).price() * factor);
    }
}
