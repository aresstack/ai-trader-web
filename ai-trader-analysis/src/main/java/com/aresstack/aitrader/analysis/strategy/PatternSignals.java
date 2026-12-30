package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter.Choice;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import static com.aresstack.aitrader.analysis.pattern.PatternKind.*;

/**
 * Buying and selling on the patterns of the chart: a candlestick pattern counts when its last candle
 * has closed, a chart formation when a close leaves it, in the direction it leaves it. The patterns are
 * recognised like the marks in the chart, so a signal has its mark there.
 */
public final class PatternSignals {
    public static final String BUY = "buyPattern";
    public static final String SELL = "sellPattern";
    public static final String STRICTNESS = "strictness";
    /** Written into the spec of a stored run instead of a strictness, when the tolerances are the user's own. */
    static final String TOLERANCES = "tolerances";
    /** The average candle and the move before a pattern have to be known, with the longest pattern after them. */
    static final int CANDLES_NEEDED = 20;
    /** The narrowest formation with the move into it and the close that leaves it. */
    static final int FORMATION_NEEDED = 40;

    /** Any pattern of the side, except the single candles that come every few days. */
    private static final int ANY = 0;
    private static final int AS_IN_THE_CHART = 0;

    /**
     * The number of each pattern is its place in this list, beginning with 1. Plans, runs and settings store
     * it: add new patterns at the end and never move one.
     */
    static final List<PatternKind> NUMBERED = List.of(
            BEARISH_FLAG, BULLISH_FLAG, CUP_AND_HANDLE, INVERTED_CUP_AND_HANDLE, DOUBLE_BOTTOM, DOUBLE_TOP, HEAD_AND_SHOULDERS,
            INVERTED_HEAD_AND_SHOULDERS, BEARISH_PENNANT, BULLISH_PENNANT, RECTANGLE, TRIANGLE, TRIPLE_BOTTOM, TRIPLE_TOP, FALLING_WEDGE, RISING_WEDGE,
            ABANDONED_BABY_BEARISH, ABANDONED_BABY_BULLISH, DARK_CLOUD_COVER, DOJI_STAR_BEARISH, DOJI_STAR_BULLISH, DOWNSIDE_TASUKI_GAP,
            DRAGONFLY_DOJI, ENGULFING_BEARISH, ENGULFING_BULLISH, EVENING_DOJI_STAR, EVENING_STAR, FALLING_THREE_METHODS, FALLING_WINDOW,
            GRAVESTONE_DOJI, HAMMER, HANGING_MAN, HARAMI_BEARISH, HARAMI_BULLISH, HARAMI_CROSS_BEARISH, HARAMI_CROSS_BULLISH, INVERTED_HAMMER,
            KICKING_BEARISH, KICKING_BULLISH, LONG_LOWER_SHADOW, LONG_UPPER_SHADOW, MARUBOZU_BLACK, MARUBOZU_WHITE, MORNING_DOJI_STAR, MORNING_STAR,
            ON_NECK, PIERCING, RISING_THREE_METHODS, RISING_WINDOW, SHOOTING_STAR, THREE_BLACK_CROWS, THREE_WHITE_SOLDIERS, TRI_STAR_BEARISH,
            TRI_STAR_BULLISH, TWEEZER_BOTTOM, TWEEZER_TOP, UPSIDE_TASUKI_GAP);

    private PatternSignals() {
    }

    // ── What can be chosen ──────────────────────────────────────

    /** The patterns to buy on, those to sell on and how strictly they are recognised. */
    static List<StrategyParameter> parameters(PatternCategory category) {
        List<StrategyParameter> parameters = new ArrayList<>();
        parameters.add(StrategyParameter.choice(BUY, "Kaufen bei", patterns(category, PatternDirection.BULLISH, "jedem Kaufmuster")));
        parameters.addAll(sellingParameters(category));
        return parameters;
    }

    /** The same for a strategy that only sells. */
    static List<StrategyParameter> sellingParameters(PatternCategory category) {
        return List.of(StrategyParameter.choice(SELL, "Verkaufen bei", patterns(category, PatternDirection.BEARISH, "jedem Verkaufsmuster")),
                StrategyParameter.choice(STRICTNESS, "Strenge", strictness()));
    }

    private static List<Choice> patterns(PatternCategory category, PatternDirection side, String any) {
        List<Choice> choices = new ArrayList<>();
        choices.add(Choice.of(ANY, any));
        for (PatternKind kind : PatternKind.of(category)) {
            int number = NUMBERED.indexOf(kind) + 1;
            // A formation that can be left on either side is on both lists; a candle without a direction is on none.
            boolean fits = kind.direction() == side || kind.direction() == PatternDirection.NEUTRAL && category == PatternCategory.CHART;
            if (number > 0 && fits) choices.add(Choice.of(number, kind.label()));
        }
        return choices;
    }

    private static List<Choice> strictness() {
        List<Choice> choices = new ArrayList<>();
        choices.add(Choice.of(AS_IN_THE_CHART, "wie im Chart"));
        for (PatternStrictness strictness : PatternStrictness.values()) choices.add(Choice.of(number(strictness), strictness.label()));
        return choices;
    }

    private static int number(PatternStrictness strictness) {
        return switch (strictness) {
            case LOOSE -> 1;
            case NORMAL -> 2;
            case STRICT -> 3;
        };
    }

    /**
     * The one pattern a strategy was told to go by.
     *
     * @param selling whether its sales are asked about instead of its purchases
     * @return empty when it takes any of them, and for a strategy that does not go by patterns
     */
    public static Optional<PatternKind> chosen(StrategySpec spec, boolean selling) {
        int number = number(spec, selling ? SELL : BUY);
        return number > 0 && number <= NUMBERED.size() ? Optional.of(NUMBERED.get(number - 1)) : Optional.empty();
    }

    /** The tolerances a strategy recognises patterns with: those of its own strictness, else those of the chart. */
    public static PatternSettings settings(StrategySpec spec, PatternSettings chart) {
        int wanted = number(spec, STRICTNESS);
        for (PatternStrictness strictness : PatternStrictness.values()) if (number(strictness) == wanted) return PatternSettings.of(strictness);
        return chart;
    }

    private static int number(StrategySpec spec, String key) {
        BigDecimal value = spec.parameters().get(key);
        return value == null ? 0 : value.intValue();
    }

    /**
     * Writes the strictness of the chart into a spec that follows it. Tolerances of the user's own have no
     * number; they leave their fingerprint, so that a run with others is another run.
     */
    static StrategySpec fixed(StrategySpec spec, StrategyDefinition definition, PatternSettings chart) {
        if (!has(definition, STRICTNESS) || spec.parameters().containsKey(TOLERANCES)) return spec;
        BigDecimal wanted = spec.parameters().get(STRICTNESS);
        if (wanted != null && wanted.signum() != 0) return spec;
        return chart.strictness().map(strictness -> spec.with(STRICTNESS, BigDecimal.valueOf(number(strictness))))
                .orElseGet(() -> spec.with(TOLERANCES, BigDecimal.valueOf(Integer.toUnsignedLong(chart.hashCode()))));
    }

    private static boolean has(StrategyDefinition definition, String key) {
        return definition.parameters().stream().anyMatch(parameter -> parameter.key().equals(key));
    }

    // ── The rules ───────────────────────────────────────────────

    static CatalogRules.Marks candles(Run run) {
        return marks(run, PatternCategory.CANDLE, CANDLES_NEEDED);
    }

    static CatalogRules.Marks formations(Run run) {
        return marks(run, PatternCategory.CHART, FORMATION_NEEDED);
    }

    /** A bar whose patterns say both is marked as neither: they contradict each other. */
    private static CatalogRules.Marks marks(Run run, PatternCategory category, int need) {
        CatalogRules.Marks marks = CatalogRules.start(run, need);
        if (marks == null) return null;
        int buy = has(run.definition, BUY) ? run.whole(BUY) : ANY;
        int sell = run.whole(SELL);
        Map<Integer, Set<String>> rising = new TreeMap<>();
        Map<Integer, Set<String>> falling = new TreeMap<>();
        // Always the whole category, as the chart does it: some shapes step back for others.
        Set<PatternKind> kinds = EnumSet.copyOf(PatternKind.of(category));
        for (PatternMatch match : PatternRegistry.standard().detect(PatternSeries.of(run.open, run.high, run.low, run.close), kinds, settings(run.spec, run.patterns))) {
            if (!match.confirmed()) continue;
            boolean up = match.direction() == PatternDirection.BULLISH;
            if (!up && match.direction() != PatternDirection.BEARISH || !wanted(match.kind(), up ? buy : sell)) continue;
            (up ? rising : falling).computeIfAbsent(match.resolvedIndex(), bar -> new LinkedHashSet<>()).add(match.kind().label());
        }
        String seen = category == PatternCategory.CANDLE ? " erkannt" : "";
        rising.forEach((bar, names) -> {
            if (!falling.containsKey(bar)) marks.longAt(bar, reason(names, seen.isEmpty() ? " nach oben verlassen" : seen));
        });
        falling.forEach((bar, names) -> {
            if (!rising.containsKey(bar)) marks.shortAt(bar, reason(names, seen.isEmpty() ? " nach unten verlassen" : seen));
        });
        return marks;
    }

    private static boolean wanted(PatternKind kind, int number) {
        int own = NUMBERED.indexOf(kind) + 1;
        return own > 0 && (number == ANY ? !kind.frequent() : number == own);
    }

    /** "Hammer und Tweezer Bottom erkannt." */
    private static String reason(Set<String> names, String what) {
        List<String> all = List.copyOf(names);
        String listed = all.size() == 1 ? all.get(0) : String.join(", ", all.subList(0, all.size() - 1)) + " und " + all.get(all.size() - 1);
        return listed + what + ".";
    }
}
